import java.time.Instant;
import java.util.List;

/** A help-desk ticket plus its history. Immutable records keep updates consistent. */
public record Ticket(long id, String title, String description, String requester,
                     String category, String priority, String status, String assignee,
                     String created, String updated, String owner, List<Event> history) {
    public record Event(String time, String text) {}
    public Ticket { history=List.copyOf(history); }
    public static final List<String> CATEGORIES=List.of("Hardware","Software","Network","Account","Other");
    public static final List<String> PRIORITIES=List.of("Low","Medium","High","Urgent");
    public static final List<String> STATUSES=List.of("Open","In progress","Waiting","Resolved");
    public static final List<String> ASSIGNEES=List.of("Unassigned","Alex Morgan","Sam Rivera","Taylor Brooks");
    public static Ticket create(long id, java.util.Map<String,String> form) {
        String now=Instant.now().toString();
        return new Ticket(id,required(form,"title",120),required(form,"description",2000),
            required(form,"requester",80),choice(form,"category",CATEGORIES),
            choice(form,"priority",PRIORITIES),"Open",choice(form,"assignee",ASSIGNEES),
            now,now,form.getOrDefault("owner",""),List.of(new Event(now,"Ticket created")));
    }
    public Ticket update(java.util.Map<String,String> form) {
        String now=Instant.now().toString();
        String t=required(form,"title",120), d=required(form,"description",2000), r=required(form,"requester",80);
        String c=choice(form,"category",CATEGORIES), p=choice(form,"priority",PRIORITIES);
        String s=choice(form,"status",STATUSES), a=choice(form,"assignee",ASSIGNEES);
        java.util.ArrayList<Event> events=new java.util.ArrayList<>(history);
        if(!status.equals(s))events.add(new Event(now,"Status: "+status+" → "+s));
        if(!priority.equals(p))events.add(new Event(now,"Priority: "+priority+" → "+p));
        if(!assignee.equals(a))events.add(new Event(now,"Assigned to "+a));
        if(!title.equals(t)||!description.equals(d)||!requester.equals(r)||!category.equals(c))
            events.add(new Event(now,"Ticket details updated"));
        String note=form.getOrDefault("note","").strip();
        if(note.length()>1000)throw new IllegalArgumentException("Note is limited to 1,000 characters.");
        if(!note.isEmpty())events.add(new Event(now,note));
        if(events.size()>200)throw new IllegalArgumentException("Ticket history is full (200 events).");
        return new Ticket(id,t,d,r,c,p,s,a,created,now,owner,events);
    }
    public Instant deadline(){
        int hours=switch(priority){case "Urgent" -> 4; case "High" -> 12; case "Medium" -> 24; default -> 72;};
        return Instant.parse(created).plus(java.time.Duration.ofHours(hours));
    }
    public boolean overdue(Instant now){return !status.equals("Resolved")&&!now.isBefore(deadline());}
    public Ticket addNote(String note,String author){
        note=note==null?"":note.strip();
        if(note.isEmpty()||note.length()>1000)throw new IllegalArgumentException("Enter a note of 1–1,000 characters.");
        if(history.size()>=200)throw new IllegalArgumentException("Ticket history is full.");
        String time=Instant.now().toString();
        var events=new java.util.ArrayList<>(history);events.add(new Event(time,author+": "+note));
        return new Ticket(id,title,description,requester,category,priority,status,assignee,created,time,owner,events);
    }
    private static String required(java.util.Map<String,String> form,String key,int max) {
        String value=form.getOrDefault(key,"").strip();
        if(value.isEmpty()||value.length()>max)throw new IllegalArgumentException(key+" must contain 1–"+max+" characters.");
        return value;
    }
    private static String choice(java.util.Map<String,String> form,String key,List<String> values) {
        String value=form.get(key);
        if(value==null||!values.contains(value))throw new IllegalArgumentException("Invalid "+key+".");
        return value;
    }
}
