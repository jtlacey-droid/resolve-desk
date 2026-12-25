import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.spec.KeySpec;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.sql.*;
import java.util.*;

/** Persistent users with salted PBKDF2-HMAC-SHA256 password hashes. */
public final class Accounts {
    public record User(String email,String name,String role,String salt,String hash) {
        public boolean staff(){return role.equals("ADMIN")||role.equals("TECHNICIAN");}
        public boolean admin(){return role.equals("ADMIN");}
    }
    public interface Storage {
        List<User> read()throws IOException;
        void write(List<User> users)throws IOException;
    }
    static final int ITERATIONS=600000;
    private static final SecureRandom RANDOM=new SecureRandom();
    private final Storage storage;
    private final Map<String,User> users=new LinkedHashMap<>();
    private final byte[] dummySalt=new byte[16];
    public Accounts(Storage storage)throws IOException{
        this.storage=storage;RANDOM.nextBytes(dummySalt);
        List<User> saved=storage.read();
        if(saved!=null){for(User u:saved)users.put(u.email(),u);}
        else{
            seed("admin@demo.local","Morgan Admin","ADMIN");
            seed("tech@demo.local","Alex Morgan","TECHNICIAN");
            seed("sam@demo.local","Sam Rivera","TECHNICIAN");
            seed("taylor@demo.local","Taylor Brooks","TECHNICIAN");
            seed("employee@demo.local","Jamie Chen","EMPLOYEE");
            storage.write(List.copyOf(users.values()));
        }
    }
    private void seed(String email,String name,String role){users.put(email,newUser(email,name,role,"DemoDesk2026!"));}
    public synchronized User register(String email,String name,String password)throws IOException{
        email=normalize(email);name=name==null?"":name.strip();
        if(!email.matches("[a-z0-9.!#$%&'*+/=?^_`{|}~-]+@[a-z0-9.-]+\\.[a-z]{2,}")||email.length()>120)throw new IllegalArgumentException("Enter a valid email address.");
        if(name.isEmpty()||name.length()>80)throw new IllegalArgumentException("Name must contain 1–80 characters.");
        if(password==null||password.length()<10||password.length()>128)throw new IllegalArgumentException("Password must contain 10–128 characters.");
        if(users.containsKey(email))throw new IllegalArgumentException("Unable to create account with that email.");
        User u=newUser(email,name,"EMPLOYEE",password);
        var next=new ArrayList<>(users.values());next.add(u);storage.write(next);users.put(email,u);return u;
    }
    public synchronized User authenticate(String email,String password){
        User u=users.get(normalize(email));if(password==null||password.length()>128)return null;
        byte[] actual=derive(password,u==null?dummySalt:Base64.getDecoder().decode(u.salt()));
        return u!=null&&MessageDigest.isEqual(actual,Base64.getDecoder().decode(u.hash()))?u:null;
    }
    public synchronized User get(String email){return users.get(email);}
    public synchronized List<String> assignees(){var names=new ArrayList<String>();names.add("Unassigned");for(User u:users.values())if(u.role().equals("TECHNICIAN"))names.add(u.name());return List.copyOf(names);}
    private static String normalize(String email){return email==null?"":email.strip().toLowerCase(Locale.ROOT);}
    private static User newUser(String email,String name,String role,String password){
        byte[] salt=new byte[16];RANDOM.nextBytes(salt);
        return new User(email,name,role,Base64.getEncoder().encodeToString(salt),Base64.getEncoder().encodeToString(derive(password,salt)));
    }
    private static byte[] derive(String password,byte[] salt){
        PBEKeySpec spec=new PBEKeySpec(password.toCharArray(),salt,ITERATIONS,256);
        try{return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();}
        catch(GeneralSecurityException e){throw new IllegalStateException("Password hashing unavailable.",e);}
        finally{spec.clearPassword();}
    }
    public static class FileStorage implements Storage{
        final Path path;public FileStorage(Path path){this.path=path.toAbsolutePath();}
        public List<User> read()throws IOException{
            if(!Files.exists(path))return null;
            Properties p=new Properties();try(Reader r=Files.newBufferedReader(path)){p.load(r);}
            try{int n=Integer.parseInt(p.getProperty("count"));if(n<1||n>10000)throw new IllegalArgumentException();List<User> users=new ArrayList<>();
                for(int i=0;i<n;i++){String k="user."+i+".";users.add(new User(req(p,k+"email"),req(p,k+"name"),req(p,k+"role"),req(p,k+"salt"),req(p,k+"hash")));}
                return users;
            }catch(RuntimeException e){throw new IOException("Invalid user data file.",e);}
        }
        static String req(Properties p,String k){return Objects.requireNonNull(p.getProperty(k));}
        public void write(List<User> users)throws IOException{
            Properties p=new Properties();p.setProperty("count",""+users.size());int i=0;
            for(User u:users){String k="user."+(i++)+".";p.setProperty(k+"email",u.email());p.setProperty(k+"name",u.name());p.setProperty(k+"role",u.role());p.setProperty(k+"salt",u.salt());p.setProperty(k+"hash",u.hash());}
            Files.createDirectories(path.getParent());Path tmp=Files.createTempFile(path.getParent(),".accounts-",".tmp");
            try{try(Writer w=Files.newBufferedWriter(tmp)){p.store(w,"Resolve Desk user hashes");}
                try{Files.move(tmp,path,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);}catch(AtomicMoveNotSupportedException e){Files.move(tmp,path,StandardCopyOption.REPLACE_EXISTING);}
            }finally{Files.deleteIfExists(tmp);}
        }
    }
    public static class SqliteAccounts implements Storage{
        final String url;
        public SqliteAccounts(Path path)throws IOException{
            Files.createDirectories(path.toAbsolutePath().getParent());url="jdbc:sqlite:"+path.toAbsolutePath();
            try(Connection c=DriverManager.getConnection(url);Statement s=c.createStatement()){
                s.executeUpdate("CREATE TABLE IF NOT EXISTS users (email TEXT PRIMARY KEY, name TEXT NOT NULL, role TEXT NOT NULL CHECK(role IN ('ADMIN','TECHNICIAN','EMPLOYEE')), salt TEXT NOT NULL, hash TEXT NOT NULL)");
            }catch(SQLException e){throw new IOException("SQLite accounts unavailable.",e);}
        }
        public List<User> read()throws IOException{
            try(Connection c=DriverManager.getConnection(url);Statement s=c.createStatement();ResultSet r=s.executeQuery("SELECT * FROM users ORDER BY rowid")){
                List<User> all=new ArrayList<>();while(r.next())all.add(new User(r.getString("email"),r.getString("name"),r.getString("role"),r.getString("salt"),r.getString("hash")));return all.isEmpty()?null:all;
            }catch(SQLException e){throw new IOException("Could not read users.",e);}
        }
        public void write(List<User> users)throws IOException{
            try(Connection c=DriverManager.getConnection(url)){c.setAutoCommit(false);
                try(PreparedStatement s=c.prepareStatement("INSERT INTO users VALUES (?,?,?,?,?) ON CONFLICT(email) DO UPDATE SET name=excluded.name,role=excluded.role,salt=excluded.salt,hash=excluded.hash")){
                    for(User u:users){s.setString(1,u.email());s.setString(2,u.name());s.setString(3,u.role());s.setString(4,u.salt());s.setString(5,u.hash());s.executeUpdate();}c.commit();
                }catch(SQLException e){c.rollback();throw e;}
            }catch(SQLException e){throw new IOException("Could not save users.",e);}
        }
    }
}
