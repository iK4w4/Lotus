package io.github.ik4w4.lotus.platform;
import java.io.*; import java.nio.file.*; import java.util.*; import java.util.concurrent.*;
/** Per-player persistent KV (properties file per player, async save).
 *  Same logical data as Paper SQLite: coins, level-xp, skills, module keys.
 *  Keys are namespaced strings e.g. "coins", "skill.mining", "pet.active". */
public final class Data {
  static Path dir; static final Map<UUID,Data> CACHE=new ConcurrentHashMap<>();
  static final ExecutorService IO=Executors.newSingleThreadExecutor(r->{Thread t=new Thread(r,"lotus-data");t.setDaemon(true);return t;});
  public final UUID id; final Properties p=new Properties(); volatile boolean dirty;
  Data(UUID id){this.id=id;}
  public static void init(Path d){dir=d; try{Files.createDirectories(d);}catch(Exception e){throw new RuntimeException(e);}}
  public static Data of(UUID id){return CACHE.computeIfAbsent(id,k->{Data d=new Data(k);
    Path f=dir.resolve(k+".properties");
    if(Files.exists(f))try(InputStream in=Files.newInputStream(f)){d.p.load(in);}catch(Exception ignored){}
    return d;});}
  public synchronized String get(String k,String def){return p.getProperty(k,def);}
  public synchronized long getLong(String k,long def){try{return Long.parseLong(p.getProperty(k,""+def));}catch(Exception e){return def;}}
  public synchronized void set(String k,String v){if(v==null)p.remove(k);else p.setProperty(k,v);dirty=true;schedule();}
  public synchronized void setLong(String k,long v){set(k,""+v);}
  public long addLong(String k,long delta,long min,long max){long v;
    synchronized(this){long cur=getLong(k,0); long sum;
      try{sum=Math.addExact(cur,delta);}catch(ArithmeticException e){
        sum=delta>0?Long.MAX_VALUE:Long.MIN_VALUE;}
      v=Math.max(min,Math.min(max,sum));setLong(k,v);} return v;}
  public synchronized Set<String> keys(){return new HashSet<>(p.stringPropertyNames());}
  void schedule(){IO.execute(this::save);}
  private final Object saveLock=new Object();
  public void save(){synchronized(saveLock){Properties copy;
    synchronized(this){if(!dirty)return;copy=(Properties)p.clone();dirty=false;}
    // Serialized copy+write: a stale snapshot can never overwrite a
    // newer one (pending loot / coins / XP reverting on disk).
    try(OutputStream o=Files.newOutputStream(dir.resolve(id+".properties"))){copy.store(o,"Lotus player data");}
    catch(Exception e){synchronized(this){dirty=true;}}}}
  public static void saveAll(){CACHE.values().forEach(Data::save);}
  // economy/level convenience (Core contract, cap 100T)
  public long coins(){return getLong("coins",1000);}
  public boolean take(long amt){if(amt<0)return false;synchronized(this){
    if(coins()<amt)return false; setLong("coins",coins()-amt); return true;}}
  public static final long MAX_COINS=100_000_000_000_000L; // 100T, fixed
  public long give(long amt){return addLong("coins",amt,0,MAX_COINS);}
  /** Give coins, return amount actually applied (cap-clamp visible). */
  public long giveApplied(long amt){if(amt<=0)return 0;
    long before=coins(); return give(amt)-before;}
}
