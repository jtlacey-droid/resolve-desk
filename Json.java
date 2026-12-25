import java.util.*;
/** Minimal JSON output encoder. API input uses UTF-8 form fields instead of JSON. */
public final class Json {
    private Json(){}
    public static String quote(String s){
        StringBuilder b=new StringBuilder("\"");
        for(int i=0;i<s.length();i++){char c=s.charAt(i);switch(c){
            case '"' -> b.append("\\\"");
            case '\\' -> b.append("\\\\");
            case '\n' -> b.append("\\n");
            case '\r' -> b.append("\\r");
            case '\t' -> b.append("\\t");
            default -> {if(c<32)b.append(String.format("\\u%04x",(int)c));else b.append(c);}
        }}
        return b.append('"').toString();
    }
    public static String ticket(Ticket t){
        StringBuilder b=new StringBuilder("{\"id\":"+t.id());
        String[] names={"title","description","requester","category","priority","status","assignee","created","updated"};
        String[] vals={t.title(),t.description(),t.requester(),t.category(),t.priority(),t.status(),t.assignee(),t.created(),t.updated()};
        for(int i=0;i<names.length;i++)b.append(',').append(quote(names[i])).append(':').append(quote(vals[i]));
        b.append(",\"deadline\":").append(quote(t.deadline().toString())).append(",\"overdue\":").append(t.overdue(java.time.Instant.now()));
        b.append(",\"history\":[");boolean first=true;
        for(var e:t.history()){if(!first)b.append(',');first=false;b.append("{\"time\":").append(quote(e.time())).append(",\"text\":").append(quote(e.text())).append('}');}
        return b.append("]}").toString();
    }
    public static String tickets(List<Ticket> rows){return "["+String.join(",",rows.stream().map(Json::ticket).toList())+"]";}
}
