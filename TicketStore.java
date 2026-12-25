import java.io.*;
import java.nio.file.*;
import java.util.*;

/** Durable local file repository. Each mutation commits one atomic snapshot. */
public class TicketStore {
    public record Snapshot(long nextId,List<Ticket> tickets) {}
    public interface Storage {
        Snapshot read() throws IOException;
        void write(Snapshot state) throws IOException;
    }
    private final Storage storage;
    private LinkedHashMap<Long,Ticket> tickets=new LinkedHashMap<>();
    private long nextId=101;
    public TicketStore(Storage storage,boolean demo) throws IOException {
        this.storage=storage;
        Snapshot state=storage.read();
        if(state!=null){
            nextId=state.nextId();
            for(Ticket t:state.tickets())tickets.put(t.id(),t);
        }else{
            if(demo)seed();
            storage.write(snapshot(nextId,tickets));
        }
    }
    public synchronized List<Ticket> list(){return tickets.values().stream().sorted(Comparator.comparing(Ticket::updated).reversed().thenComparing(Comparator.comparingLong(Ticket::id).reversed())).toList();}
    public synchronized Ticket get(long id){Ticket t=tickets.get(id);if(t==null)throw new NoSuchElementException("Ticket not found.");return t;}
    public synchronized Ticket create(Map<String,String> form)throws IOException{
        Ticket t=Ticket.create(nextId,form);
        LinkedHashMap<Long,Ticket> copy=new LinkedHashMap<>(tickets);copy.put(t.id(),t);
        commit(nextId+1,copy);return t;
    }
    public synchronized Ticket update(long id,Map<String,String> form)throws IOException{
        Ticket t=get(id).update(form);
        LinkedHashMap<Long,Ticket> copy=new LinkedHashMap<>(tickets);copy.put(id,t);
        commit(nextId,copy);return t;
    }
    public synchronized Ticket note(long id,String note,String author)throws IOException{
        Ticket t=get(id).addNote(note,author);
        LinkedHashMap<Long,Ticket> copy=new LinkedHashMap<>(tickets);copy.put(id,t);
        commit(nextId,copy);return t;
    }
    public synchronized void delete(long id)throws IOException{
        get(id);LinkedHashMap<Long,Ticket> copy=new LinkedHashMap<>(tickets);copy.remove(id);commit(nextId,copy);
    }
    private static Snapshot snapshot(long id,Map<Long,Ticket> t){return new Snapshot(id,List.copyOf(t.values()));}
    private void commit(long id,LinkedHashMap<Long,Ticket> copy)throws IOException{storage.write(snapshot(id,copy));tickets=copy;nextId=id;}
    private void seed(){
        String[][] sample={
            {"VPN connection drops after login","VPN disconnects when connecting from home.","Jamie Chen","Network","High","In progress","Alex Morgan"},
            {"Laptop will not start","Laptop shows a blank screen after power on.","Morgan Lee","Hardware","Urgent","Open","Unassigned"},
            {"Request access to shared drive","Need access to the training folder.","Drew Patel","Account","Medium","Waiting","Sam Rivera"},
            {"Printer shows offline","Printer is connected but not available.","Casey Green","Hardware","Low","Resolved","Taylor Brooks"},
            {"Email client not syncing","New messages are not appearing in desktop mail.","Riley Carter","Software","Medium","Open","Unassigned"},
            {"Install reporting application","Install the approved reporting tool on a work laptop.","Avery Hill","Software","Low","Resolved","Sam Rivera"},
            {"Password reset request","User cannot sign in to the test account.","Jordan Reed","Account","High","In progress","Taylor Brooks"}
        };
        for(int i=0;i<sample.length;i++){
            String[] s=sample[i];
            String time=java.time.Instant.now().minus(java.time.Duration.ofHours((i+1)*7L)).toString();
            long id=nextId++;
            tickets.put(id,new Ticket(id,s[0],s[1],s[2],s[3],s[4],s[5],s[6],time,time,i==0?"employee@demo.local":"demo-"+i,List.of(new Ticket.Event(time,"Demo ticket created"))));
        }
    }
    public static class FileStorage implements Storage {
        private final Path path;
        public FileStorage(Path path){this.path=path.toAbsolutePath();}
        public Snapshot read()throws IOException{
            if(!Files.exists(path))return null;
            Properties p=new Properties();
            try(Reader r=Files.newBufferedReader(path)){p.load(r);}
            try{
                long next=Long.parseLong(p.getProperty("nextId"));int count=Integer.parseInt(p.getProperty("count"));
                if(count<0||count>100000)throw new IllegalArgumentException();
                List<Ticket> rows=new ArrayList<>();Set<Long> ids=new HashSet<>();
                for(int i=0;i<count;i++){
                    String k="ticket."+i+".";
                    long id=Long.parseLong(p.getProperty(k+"id"));
                    if(id<1||id>=next||!ids.add(id))throw new IllegalArgumentException();
                    int n=Integer.parseInt(p.getProperty(k+"events"));
                    if(n<0||n>200)throw new IllegalArgumentException();
                    List<Ticket.Event> events=new ArrayList<>();
                    for(int j=0;j<n;j++)events.add(new Ticket.Event(req(p,k+"event."+j+".time"),req(p,k+"event."+j+".text")));
                    rows.add(new Ticket(id,req(p,k+"title"),req(p,k+"description"),req(p,k+"requester"),
                        req(p,k+"category"),req(p,k+"priority"),req(p,k+"status"),req(p,k+"assignee"),
                        req(p,k+"created"),req(p,k+"updated"),p.getProperty(k+"owner",""),events));
                }
                if(next<101)throw new IllegalArgumentException();
                return new Snapshot(next,rows);
            }catch(RuntimeException e){throw new IOException("Ticket data file is invalid; it has not been overwritten.",e);}
        }
        private static String req(Properties p,String name){return Objects.requireNonNull(p.getProperty(name));}
        public void write(Snapshot state)throws IOException{
            Properties p=new Properties();p.setProperty("nextId",""+state.nextId());p.setProperty("count",""+state.tickets().size());
            int i=0;
            for(Ticket t:state.tickets()){
                String k="ticket."+(i++)+".";
                String[] keys={"id","title","description","requester","category","priority","status","assignee","created","updated","owner"};
                String[] values={""+t.id(),t.title(),t.description(),t.requester(),t.category(),t.priority(),t.status(),t.assignee(),t.created(),t.updated(),t.owner()};
                for(int j=0;j<keys.length;j++)p.setProperty(k+keys[j],values[j]);
                p.setProperty(k+"events",""+t.history().size());
                for(int j=0;j<t.history().size();j++){
                    var e=t.history().get(j);p.setProperty(k+"event."+j+".time",e.time());p.setProperty(k+"event."+j+".text",e.text());
                }
            }
            Files.createDirectories(path.getParent());
            Path tmp=Files.createTempFile(path.getParent(),".tickets-",".tmp");
            try{
                try(Writer w=Files.newBufferedWriter(tmp)){p.store(w,"Resolve Desk local tickets");}
                try{Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}
                catch(AtomicMoveNotSupportedException e){Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);}
            }finally{Files.deleteIfExists(tmp);}
        }
    }
}
