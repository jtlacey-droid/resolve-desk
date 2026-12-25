import com.sun.net.httpserver.HttpExchange;
import java.security.SecureRandom;
import java.time.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/** Single-process sessions with a fixed eight-hour expiration and HttpOnly cookie. */
public final class Sessions {
    private record Session(String email,Instant expires) {}
    private final Map<String,Session> sessions=new ConcurrentHashMap<>();
    private final SecureRandom random=new SecureRandom();
    public String token(HttpExchange e){
        List<String> headers=e.getRequestHeaders().get("Cookie");if(headers==null)return "";
        for(String header:headers)for(String item:header.split(";")){
            String value=item.trim();if(value.startsWith("RD_SESSION="))return value.substring(11);
        }return "";
    }
    public void start(HttpExchange e,Accounts.User u){
        logout(e);sessions.entrySet().removeIf(x->!x.getValue().expires().isAfter(Instant.now()));
        byte[] bytes=new byte[32];random.nextBytes(bytes);String token=Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        sessions.put(token,new Session(u.email(),Instant.now().plus(Duration.ofHours(8))));
        e.getResponseHeaders().set("Set-Cookie","RD_SESSION="+token+"; Path=/; HttpOnly; SameSite=Strict; Max-Age=28800");
    }
    public Accounts.User user(HttpExchange e,Accounts accounts){
        String token=token(e);Session s=sessions.get(token);
        if(s==null)return null;if(!s.expires().isAfter(Instant.now())){sessions.remove(token);return null;}return accounts.get(s.email());
    }
    public void logout(HttpExchange e){sessions.remove(token(e));e.getResponseHeaders().set("Set-Cookie","RD_SESSION=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0");}
}
