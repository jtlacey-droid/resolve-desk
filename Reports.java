import java.time.Instant;
import java.util.List;
public final class Reports {
    private Reports(){}
    public static String csv(List<Ticket> tickets){
        StringBuilder out=new StringBuilder("ID,Title,Requester,Category,Priority,Status,Assignee,Created,Updated,SLA deadline,Overdue\r\n");
        Instant now=Instant.now();
        for(Ticket t:tickets){
            String[] cells={"HD-"+t.id(),t.title(),t.requester(),t.category(),t.priority(),t.status(),t.assignee(),t.created(),t.updated(),t.deadline().toString(),t.overdue(now)?"Yes":"No"};
            for(int i=0;i<cells.length;i++){if(i>0)out.append(',');out.append(cell(cells[i]));}out.append("\r\n");
        }return out.toString();
    }
    static String cell(String text){
        String trimmed=text.stripLeading();
        if(!trimmed.isEmpty()&&"=+-@".indexOf(trimmed.charAt(0))>=0)text="'"+text;
        return "\""+text.replace("\"","\"\"")+"\"";
    }
}
