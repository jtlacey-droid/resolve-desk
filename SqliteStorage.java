import java.io.IOException;
import java.nio.file.*;
import java.sql.*;
import java.util.*;

/** Optional JDBC SQLite storage (requires the sqlite-jdbc dependency in pom.xml).
 *  File storage is the dependency-free default.
 */
public class SqliteStorage implements TicketStore.Storage {
    private final String url;
    public SqliteStorage(Path path)throws IOException {
        Files.createDirectories(path.toAbsolutePath().getParent());
        url="jdbc:sqlite:"+path.toAbsolutePath();
        try(Connection c=open();Statement s=c.createStatement()){
            s.executeUpdate("CREATE TABLE IF NOT EXISTS metadata (id INTEGER PRIMARY KEY CHECK(id=1), next_id INTEGER NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS tickets (id INTEGER PRIMARY KEY, title TEXT NOT NULL, description TEXT NOT NULL, requester TEXT NOT NULL, category TEXT NOT NULL, priority TEXT NOT NULL, status TEXT NOT NULL, assignee TEXT NOT NULL, created TEXT NOT NULL, updated TEXT NOT NULL, owner TEXT NOT NULL)");
            s.executeUpdate("CREATE TABLE IF NOT EXISTS events (ticket_id INTEGER NOT NULL REFERENCES tickets(id) ON DELETE CASCADE, seq INTEGER NOT NULL, time TEXT NOT NULL, text TEXT NOT NULL, PRIMARY KEY(ticket_id,seq))");
        }catch(SQLException e){throw new IOException("SQLite requires the Maven JDBC dependency.",e);}
    }
    private Connection open()throws SQLException{
        Connection c=DriverManager.getConnection(url);
        try(Statement s=c.createStatement()){s.execute("PRAGMA foreign_keys=ON");}
        catch(SQLException e){c.close();throw e;}
        return c;
    }
    @Override public TicketStore.Snapshot read()throws IOException{
        try(Connection c=open()){
            long next;
            try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT next_id FROM metadata WHERE id=1")){
                if(!r.next())return null;next=r.getLong(1);
            }
            Map<Long,List<Ticket.Event>> events=new HashMap<>();
            try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT * FROM events ORDER BY ticket_id, seq")){
                while(r.next())events.computeIfAbsent(r.getLong("ticket_id"),k->new ArrayList<>()).add(new Ticket.Event(r.getString("time"),r.getString("text")));
            }
            List<Ticket> tickets=new ArrayList<>();
            try(Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT * FROM tickets ORDER BY id")){
                while(r.next()){
                    long id=r.getLong("id");tickets.add(new Ticket(id,r.getString("title"),r.getString("description"),r.getString("requester"),r.getString("category"),r.getString("priority"),r.getString("status"),r.getString("assignee"),r.getString("created"),r.getString("updated"),r.getString("owner"),events.getOrDefault(id,List.of())));
                }
            }
            return new TicketStore.Snapshot(next,tickets);
        }catch(SQLException e){throw new IOException("Could not read SQLite data.",e);}
    }
    @Override public void write(TicketStore.Snapshot snapshot)throws IOException{
        try(Connection c=open()){
            c.setAutoCommit(false);
            try(Statement clear=c.createStatement();
                PreparedStatement ticket=c.prepareStatement("INSERT INTO tickets VALUES (?,?,?,?,?,?,?,?,?,?,?)");
                PreparedStatement event=c.prepareStatement("INSERT INTO events VALUES (?,?,?,?)");
                PreparedStatement meta=c.prepareStatement("INSERT INTO metadata VALUES (1,?) ON CONFLICT(id) DO UPDATE SET next_id=excluded.next_id")){
                clear.executeUpdate("DELETE FROM events");clear.executeUpdate("DELETE FROM tickets");
                for(Ticket t:snapshot.tickets()){
                    ticket.setLong(1,t.id());String[] fields={t.title(),t.description(),t.requester(),t.category(),t.priority(),t.status(),t.assignee(),t.created(),t.updated(),t.owner()};
                    for(int i=0;i<fields.length;i++)ticket.setString(i+2,fields[i]);ticket.executeUpdate();
                    int i=0;for(var e:t.history()){event.setLong(1,t.id());event.setInt(2,i++);event.setString(3,e.time());event.setString(4,e.text());event.executeUpdate();}
                }
                meta.setLong(1,snapshot.nextId());meta.executeUpdate();c.commit();
            }catch(SQLException e){c.rollback();throw e;}
        }catch(SQLException e){throw new IOException("Could not save SQLite data.",e);}
    }
}
