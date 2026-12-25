import java.net.URI;
import java.net.URLEncoder;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

public class HelpDeskTests {
    static int passed;
    static String base;
    public static void main(String[] args)throws Exception{
        Path dir=Files.createTempDirectory("resolve-v2-tests-");
        try{
            boolean sqlite=List.of(args).contains("--sqlite");
            TicketStore.Storage ticketStorage=sqlite?new SqliteStorage(dir.resolve("test.db")):new TicketStore.FileStorage(dir.resolve("tickets.properties"));
            Accounts.Storage accountStorage=sqlite?new Accounts.SqliteAccounts(dir.resolve("test.db")):new Accounts.FileStorage(dir.resolve("accounts.properties"));
            TicketStore store=new TicketStore(ticketStorage,true);
            Accounts accounts=new Accounts(accountStorage);
            check(accounts.authenticate("admin@demo.local","bad")==null,"incorrect password");
            check(accounts.authenticate("admin@demo.local","DemoDesk2026!").admin(),"admin role");
            check(!accounts.get("admin@demo.local").hash().contains("DemoDesk2026!"),"hashed password");
            check(!accounts.get("admin@demo.local").salt().equals(accounts.get("tech@demo.local").salt()),"unique salt");
            check(store.list().size()==7,"demo seed");
            Ticket urgent=store.get(102);
            check(urgent.deadline().equals(Instant.parse(urgent.created()).plusSeconds(4*3600)),"priority deadline");
            check(urgent.overdue(urgent.deadline()),"overdue at deadline");
            check(!store.get(104).overdue(Instant.MAX),"resolved not overdue");
            check(Reports.cell("=2+2").equals("\"'=2+2\""),"CSV formula escaped");
            check(Reports.cell("a,b").equals("\"a,b\""),"CSV commas escaped");
            check(Json.quote("a\"b\n").equals("\"a\\\"b\\n\""),"JSON escaped");
            var server=Main.start(0,Path.of("web"),store,accounts);
            try{
                base="http://127.0.0.1:"+server.getAddress().getPort();
                HttpClient client=HttpClient.newHttpClient();
                check(call(client,"","GET","/api/health",null).statusCode()==200,"health");
                check(call(client,"","GET","/",null).body().contains("ResolveDesk"),"serve HTML");
                check(call(client,"","GET","/style.css",null).statusCode()==200,"CSS");
                check(call(client,"","GET","/app.js",null).statusCode()==200,"JavaScript");
                check(call(client,"","GET","/api/tickets",null).statusCode()==401,"anonymous denied");
                check(call(client,"","POST","/api/login",Map.of("email","admin@demo.local","password","wrong")).statusCode()==401,"invalid login");
                String admin=login(client,"admin@demo.local");
                String tech=login(client,"tech@demo.local");
                String employee=login(client,"employee@demo.local");
                check(call(client,admin,"GET","/api/me",null).body().contains("ADMIN"),"session role");
                check(call(client,admin,"GET","/api/tickets",null).body().contains("Laptop will not start"),"admin sees all");
                check(!call(client,employee,"GET","/api/tickets",null).body().contains("Laptop will not start"),"employee list isolated");
                check(call(client,employee,"GET","/api/tickets/102",null).statusCode()==404,"employee cannot access other request");
                check(call(client,employee,"GET","/api/tickets/101",null).statusCode()==200,"employee own request");
                Map<String,String> f=new HashMap<>(Map.of("title","Demo issue","description","Testing workflow","requester","Pretend admin","owner","admin@demo.local","category","Hardware","priority","High","assignee","Alex Morgan"));
                var created=call(client,employee,"POST","/api/tickets",f);
                check(created.statusCode()==201&&created.body().contains("\"id\":108"),"employee creates issue");
                check(created.body().contains("Jamie Chen")&&created.body().contains("Unassigned"),"server controls owner and assignee");
                check(store.get(108).owner().equals("employee@demo.local"),"owner cannot be forged");
                f.put("status","Resolved");f.put("note","Fixed");
                check(call(client,employee,"PUT","/api/tickets/108",f).statusCode()==403,"employee cannot resolve");
                check(call(client,employee,"POST","/api/tickets/108/notes",Map.of("note","More information")).statusCode()==200,"employee note");
                check(call(client,tech,"PUT","/api/tickets/103",f).statusCode()==403,"technician cannot edit other's ticket");
                check(call(client,tech,"PUT","/api/tickets/108",f).statusCode()==200,"technician claims unassigned");
                check(store.get(108).status().equals("Resolved")&&store.get(108).assignee().equals("Alex Morgan"),"claim and resolve saved");
                check(store.get(108).history().stream().anyMatch(e->e.text().contains("More information")),"note stored");
                check(call(client,tech,"DELETE","/api/tickets/108",null).statusCode()==403,"technician cannot delete");
                check(call(client,employee,"GET","/api/report.csv",null).statusCode()==403,"employee cannot export");
                check(call(client,tech,"GET","/api/report.csv",null).statusCode()==403,"technician cannot export");
                var report=call(client,admin,"GET","/api/report.csv",null);
                check(report.statusCode()==200&&report.body().contains("SLA deadline")&&report.body().contains("Demo issue"),"admin CSV");
                check(report.headers().firstValue("Content-Disposition").orElse("").contains("attachment"),"CSV download");
                var registered=call(client,"","POST","/api/register",Map.of("email","another@example.com","name","New User","password","LongPassword123!","role","ADMIN"));
                check(registered.statusCode()==201&&registered.body().contains("EMPLOYEE")&&!registered.body().contains("ADMIN"),"registration cannot elevate role");
                String newUser=cookie(registered);
                check(call(client,newUser,"GET","/api/tickets/108",null).statusCode()==404,"new employee isolated");
                check(call(client,admin,"POST","/api/tickets",Map.of("title","Incomplete")).statusCode()==400,"validation");
                check(call(client,admin,"DELETE","/api/tickets/108",null).statusCode()==200,"admin delete");
                check(call(client,admin,"GET","/api/tickets/108",null).statusCode()==404,"delete persisted");
                var cross=HttpRequest.newBuilder(URI.create(base+"/api/tickets/101")).header("Origin","https://example.org").header("Cookie",admin).DELETE().build();
                check(client.send(cross,HttpResponse.BodyHandlers.ofString()).statusCode()==403,"cross-origin mutation blocked");
                check(call(client,admin,"GET","/data-v2/accounts.properties",null).statusCode()==404,"account file not served");
                check(call(client,admin,"POST","/api/logout",Map.of()).statusCode()==200,"logout");
                check(call(client,admin,"GET","/api/me",null).statusCode()==401,"revoked session");
            }finally{server.stop(0);}
            TicketStore reopened=new TicketStore(ticketStorage,true);
            Accounts reopenedAccounts=new Accounts(accountStorage);
            check(reopened.list().size()==7,"ticket data survives restart");
            check(reopenedAccounts.authenticate("another@example.com","LongPassword123!")!=null,"registered account survives restart");
            check(reopened.create(Map.of("title","Next","description","Next issue","requester","Test","category","Other","priority","Low","assignee","Unassigned")).id()==109,"IDs not reused");
            System.out.println("All "+passed+" Resolve Desk checks passed"+(sqlite?" (SQLite).":" (file storage)."));
        }finally{try(var paths=Files.walk(dir)){for(Path p:paths.sorted(Comparator.reverseOrder()).toList())Files.deleteIfExists(p);}}
    }
    private static String login(HttpClient c,String email)throws Exception{
        var r=call(c,"","POST","/api/login",Map.of("email",email,"password","DemoDesk2026!"));
        check(r.statusCode()==200,"login "+email);check(r.headers().firstValue("Set-Cookie").orElse("").contains("HttpOnly"),"HttpOnly cookie");return cookie(r);
    }
    private static String cookie(HttpResponse<String> r){return r.headers().firstValue("Set-Cookie").orElseThrow().split(";")[0];}
    private static HttpResponse<String> call(HttpClient c,String cookie,String method,String path,Map<String,String> form)throws Exception{
        HttpRequest.Builder b=HttpRequest.newBuilder(URI.create(base+path));if(!cookie.isEmpty())b.header("Cookie",cookie);
        if(form==null)b.method(method,HttpRequest.BodyPublishers.noBody());
        else{StringJoiner values=new StringJoiner("&");for(var x:form.entrySet())values.add(URLEncoder.encode(x.getKey(),StandardCharsets.UTF_8)+"="+URLEncoder.encode(x.getValue(),StandardCharsets.UTF_8));
            b.header("Content-Type","application/x-www-form-urlencoded").method(method,HttpRequest.BodyPublishers.ofString(values.toString()));}
        return c.send(b.build(),HttpResponse.BodyHandlers.ofString());
    }
    private static void check(boolean condition,String name){if(!condition)throw new AssertionError("Failed: "+name);passed++;}
}
