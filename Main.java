import com.sun.net.httpserver.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.Executors;

/** Local authenticated REST server. Keep this demo bound to loopback. */
public class Main {
    public static void main(String[] args)throws IOException{
        List<String> options=List.of(args);
        int port=Integer.getInteger("port",8080);
        Path root=Path.of("").toAbsolutePath();
        Path web=root.resolve("web");
        if(!Files.isRegularFile(web.resolve("index.html")))throw new IOException("Run Main with the project folder as working directory (web/index.html must exist).");
        boolean sqlite=options.contains("--sqlite");
        if(!sqlite&&!options.contains("--file")){
            try{Class.forName("org.sqlite.JDBC");sqlite=true;}
            catch(ClassNotFoundException ignored){/* No Maven driver: use the local file repository. */}
        }
        if(options.contains("--sqlite")&&options.contains("--file"))throw new IllegalArgumentException("Choose one storage mode.");
        Path data=root.resolve("data-v2");
        TicketStore.Storage storage=sqlite?new SqliteStorage(data.resolve("resolve.db")):new TicketStore.FileStorage(data.resolve("tickets.properties"));
        Accounts.Storage userStorage=sqlite?new Accounts.SqliteAccounts(data.resolve("resolve.db")):new Accounts.FileStorage(data.resolve("accounts.properties"));
        TicketStore store=new TicketStore(storage,!options.contains("--empty"));
        Accounts accounts=new Accounts(userStorage);
        HttpServer server=start(port,web,store,accounts);
        System.out.println("Storage: "+(sqlite?"SQLite":"local files"));
        System.out.println("Resolve Desk is running at http://127.0.0.1:"+server.getAddress().getPort());
        System.out.println("Open the link in your browser. Press Stop in IntelliJ to shut down.");
    }
    public static HttpServer start(int port,Path web,TicketStore store,Accounts accounts)throws IOException{
        Sessions sessions=new Sessions();
        LoginLimit loginLimit=new LoginLimit();
        HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",port),0);
        server.createContext("/",exchange->{
            try{
                String path=exchange.getRequestURI().getPath(), method=exchange.getRequestMethod();
                String host=exchange.getRequestHeaders().getFirst("Host");
                if(host==null||!host.matches("(?i)(localhost|127\\.0\\.0\\.1)(:[0-9]+)?")){
                    error(exchange,403,"Use the local server address.");return;
                }
                if(path.startsWith("/api/")){
                    if(!method.equals("GET")&&!safeOrigin(exchange)){send(exchange,403,"{\"error\":\"Cross-origin changes are not allowed.\"}","application/json");return;}
                    api(exchange,path,method,store,accounts,sessions,loginLimit);
                }else{
                    if(!method.equals("GET")){send(exchange,405,"Method not allowed","text/plain");return;}
                    String name=switch(path){case "/" , "/index.html" -> "index.html";case "/style.css" -> "style.css";case "/app.js" -> "app.js";default -> null;};
                    if(name==null){send(exchange,404,"Not found","text/plain");return;}
                    send(exchange,200,Files.readString(web.resolve(name)),name.endsWith(".css")?"text/css":name.endsWith(".js")?"text/javascript":"text/html");
                }
            }catch(IllegalArgumentException e){error(exchange,400,e.getMessage());}
            catch(NoSuchElementException e){error(exchange,404,e.getMessage());}
            catch(Exception e){System.err.println(e);error(exchange,500,"Server could not complete the request.");}
            finally{exchange.close();}
        });
        server.setExecutor(Executors.newFixedThreadPool(4,r->{Thread t=new Thread(r);t.setDaemon(true);return t;}));
        server.start();return server;
    }
    private static boolean safeOrigin(HttpExchange e){
        String origin=e.getRequestHeaders().getFirst("Origin");
        if(origin==null)return true;
        String host=e.getRequestHeaders().getFirst("Host");
        return origin.equals("http://"+host);
    }
    private static void api(HttpExchange e,String path,String method,TicketStore store,Accounts accounts,Sessions sessions,LoginLimit loginLimit)throws IOException{
        if(path.equals("/api/health")&&method.equals("GET")){send(e,200,"{\"status\":\"ok\"}","application/json");return;}
        if(path.equals("/api/login")&&method.equals("POST")){
            if(!loginLimit.allow()){error(e,429,"Too many login attempts. Try again in one minute.");return;}
            Map<String,String> f=form(e);Accounts.User user=accounts.authenticate(f.get("email"),f.get("password"));
            if(user==null){error(e,401,"Invalid email or password.");return;}
            sessions.start(e,user);send(e,200,userJson(user),"application/json");return;
        }
        if(path.equals("/api/register")&&method.equals("POST")){
            if(!loginLimit.allow()){error(e,429,"Too many attempts. Try again in one minute.");return;}
            Map<String,String> f=form(e);Accounts.User user=accounts.register(f.get("email"),f.get("name"),f.get("password"));
            sessions.start(e,user);send(e,201,userJson(user),"application/json");return;
        }
        if(path.equals("/api/logout")&&method.equals("POST")){sessions.logout(e);send(e,200,"{\"ok\":true}","application/json");return;}
        Accounts.User user=sessions.user(e,accounts);
        if(user==null){error(e,401,"Please sign in.");return;}
        if(path.equals("/api/me")&&method.equals("GET")){send(e,200,userJson(user),"application/json");return;}
        if(path.equals("/api/report.csv")&&method.equals("GET")){
            if(!user.admin()){error(e,403,"Only administrators can export reports.");return;}
            e.getResponseHeaders().set("Content-Disposition","attachment; filename=resolve-tickets.csv");
            send(e,200,"\uFEFF"+Reports.csv(store.list()),"text/csv");return;
        }
        if(path.equals("/api/tickets")){
            switch(method){
                case "GET" -> send(e,200,Json.tickets(store.list().stream().filter(t->visible(user,t)).toList()),"application/json");
                case "POST" -> {
                    Map<String,String> f=form(e);
                    // Never trust ownership, role or requester name supplied by a client.
                    f.put("owner",user.email());f.put("requester",user.name());
                    f.put("assignee",user.admin()?f.getOrDefault("assignee","Unassigned"):"Unassigned");
                    send(e,201,Json.ticket(store.create(f)),"application/json");
                }
                default -> error(e,405,"Method not allowed.");
            }return;
        }
        if(path.matches("/api/tickets/[0-9]+/notes")&&method.equals("POST")){
            long id=Long.parseLong(path.split("/")[3]);
            synchronized(store){
                Ticket t=store.get(id);if(!visible(user,t)){error(e,404,"Ticket not found.");return;}
                if(user.staff()&&!user.admin()&&!t.assignee().equals(user.name())){error(e,403,"Only the assigned technician or administrator can add staff notes.");return;}
                send(e,200,Json.ticket(store.note(id,form(e).get("note"),user.name())),"application/json");
            }return;
        }
        if(path.matches("/api/tickets/[0-9]+")){
            long id=Long.parseLong(path.substring("/api/tickets/".length()));
            synchronized(store){
                Ticket t=store.get(id);if(!visible(user,t)){error(e,404,"Ticket not found.");return;}
                switch(method){
                    case "GET" -> send(e,200,Json.ticket(t),"application/json");
                    case "PUT" -> {
                        if(!user.staff()){error(e,403,"Employees cannot change ticket status or assignment.");return;}
                        Map<String,String> f=form(e);f.put("requester",t.requester());
                        if(!user.admin()){
                            boolean own=t.assignee().equals(user.name()), claim=t.assignee().equals("Unassigned")&&user.name().equals(f.get("assignee"));
                            if(!own&&!claim){error(e,403,"Claim this ticket first, or ask an administrator to assign it.");return;}
                            if(!user.name().equals(f.get("assignee"))){error(e,403,"Technicians may only assign tickets to themselves.");return;}
                        }
                        String note=f.getOrDefault("note","").strip();
                        if(!note.isEmpty())f.put("note",user.name()+": "+note);
                        send(e,200,Json.ticket(store.update(id,f)),"application/json");
                    }
                    case "DELETE" -> {
                        if(!user.admin()){error(e,403,"Only administrators can delete tickets.");return;}
                        store.delete(id);send(e,200,"{\"deleted\":true}","application/json");
                    }
                    default -> error(e,405,"Method not allowed.");
                }
            }return;
        }
        error(e,404,"Endpoint not found.");
    }
    private static boolean visible(Accounts.User user,Ticket t){return user.staff()||user.email().equals(t.owner());}
    private static String userJson(Accounts.User user){
        return "{\"email\":"+Json.quote(user.email())+",\"name\":"+Json.quote(user.name())+",\"role\":"+Json.quote(user.role())+"}";
    }
    private static class LoginLimit{
        private final java.util.ArrayDeque<Long> attempts=new java.util.ArrayDeque<>();
        synchronized boolean allow(){
            long now=System.currentTimeMillis();while(!attempts.isEmpty()&&attempts.peek()<now-60000)attempts.remove();
            if(attempts.size()>=12)return false;attempts.add(now);return true;
        }
    }
    private static Map<String,String> form(HttpExchange e)throws IOException{
        String content=e.getRequestHeaders().getFirst("Content-Type");
        if(content==null||!content.toLowerCase(Locale.ROOT).startsWith("application/x-www-form-urlencoded"))
            throw new IllegalArgumentException("Use application/x-www-form-urlencoded.");
        byte[] bytes=e.getRequestBody().readNBytes(32769);
        if(bytes.length>32768)throw new IllegalArgumentException("Request body too large.");
        Map<String,String> map=new HashMap<>();
        for(String field:new String(bytes,StandardCharsets.UTF_8).split("&")){
            int n=field.indexOf('=');if(n>=0)map.put(URLDecoder.decode(field.substring(0,n),StandardCharsets.UTF_8),URLDecoder.decode(field.substring(n+1),StandardCharsets.UTF_8));
        }
        return map;
    }
    private static void error(HttpExchange e,int status,String msg)throws IOException{send(e,status,"{\"error\":"+Json.quote(msg==null?"Invalid request.":msg)+"}","application/json");}
    private static void send(HttpExchange e,int status,String body,String content)throws IOException{
        byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
        e.getResponseHeaders().set("Content-Type",content+"; charset=utf-8");
        e.getResponseHeaders().set("Cache-Control","no-store");
        e.getResponseHeaders().set("X-Content-Type-Options","nosniff");
        e.getResponseHeaders().set("Content-Security-Policy","default-src 'self'; style-src 'self' 'unsafe-inline'; script-src 'self'; object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'");
        e.sendResponseHeaders(status,bytes.length);
        try(OutputStream out=e.getResponseBody()){out.write(bytes);}
    }
}
