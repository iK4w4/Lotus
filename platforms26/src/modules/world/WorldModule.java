package io.github.ik4w4.lotus.modules.world;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import io.github.ik4w4.lotus.core.economy.CoinMath;
import io.github.ik4w4.lotus.modules.core.CoreModule;
import io.github.ik4w4.lotus.platform.*;
import io.github.ik4w4.lotus.world.WorldMath;
import net.minecraft.commands.*;
import net.minecraft.network.chat.*;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.chat.numbers.BlankFormat;
import net.minecraft.network.protocol.game.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.*;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.*;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.scores.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
/** LotusWorld common port (Fabric+NeoForge 26.3). Numbers/messages from
 *  lotus-world config.yml/messages.yml defaults; pure math via WorldMath.
 *  Protection (part 2): cancellable break/place/interact/entity hooks
 *  both loaders via Lotus.canModify; explosion/piston via
 *  protectionKey (NeoForge events, Fabric mixins); cross-boundary
 *  hoppers frozen by tick scan. Claims persist in a server registry
 *  (offline owners protected too). Trust list per owner.
 *  Boss (summon GUI, damage-split reward) also lives here:
 *  /lotus boss, /lotus world boss reset. */
public final class WorldModule implements Lotus.Module {
  public String id(){return "lotusworld";}
  // config defaults
  // Paper claim.* keys (legacy world.* aliases honoured).
  static int claimMin(){return (int)Math.max(1,Cfg.lng("claim.min-side",8));}
  static int claimMax(){return (int)Math.max(claimMin(),Cfg.lng("claim.max-side",64));}
  static int claimMaxArea(){return (int)Math.max(1,Cfg.lng("claim.max-area",4096));}
  static int claimRefundPct(){return (int)Math.max(0,Math.min(100,
    Cfg.lng("claim.refund-percent",50)));}
  static long claimCostPerBlock(){return Math.max(0,
    Cfg.lngAny(1,"claim.cost-per-block","world.claim-cost-per-block"));}
  static int claimMaxPer(){return (int)Math.max(1,
    Cfg.lngAny(3,"claim.max-per-player","world.claim-max-per-player"));}
  static int lobbyRadius(){return (int)Math.max(0,Cfg.lngAny(32,"lobby.protection-radius","world.lobby-radius"));}
  // Paper rtp.* config keys, same defaults both platforms.
  static int rtpRadius(){return (int)Math.max(16,Math.min(30000000,
    Cfg.lng("rtp.radius",12000)));}
  static int rtpMin(){return (int)Math.max(0,Math.min(rtpRadius(),
    Cfg.lng("rtp.min-radius",1000)));}
  static int rtpAttempts(){return (int)Math.max(1,Math.min(200,
    Cfg.lng("rtp.max-attempts",12)));}
  static long rtpCdMs(){return Math.max(0,Math.min(86400,
    Cfg.lng("rtp.cooldown-seconds",60)))*1000L;}
  static int rtpWarmup(){return (int)Math.max(0,Math.min(30,
    Cfg.lng("rtp.warmup-seconds",3)));}
  static final long BACK_CD_MS=60_000,TPA_TIMEOUT_MS=60_000;
  static final List<Long> DAILY=List.of(200L,300L,450L,650L,900L,1300L,2000L);
  static final Map<Integer,Long> DAILY_TABLE=Map.of(14,3000L,21,4500L,30,7500L);
  static final String[] RULES={"&d&l✦ LOTUS RULES ✦","&e1. &fNo griefing or stealing.",
    "&e2. &fNo hacks, dupes or exploits.","&e3. &fBe kind. Small server, friends first.",
    "&e4. &fClaim: &e/lotus claim pos1&f, &epos2&f, &ebuy"};
  static final String[][] KIT={{"stone_sword","1"},{"stone_pickaxe","1"},{"stone_axe","1"},
    {"bread","16"},{"torch","32"},{"purple_bed","1"},{"oak_boat","1"}};
  static final Map<String,String> RANKS=Map.of("owner","&c&l[OWNER]","admin","&c&l[ADMIN]",
    "vip","&d&l[VIP]","friend","&a&l[FRIEND]","member","&a[MEMBER]","guest","&7[GUEST]");
  static final Map<String,Integer> RANK_WEIGHT=Map.of("owner",100,"admin",80,
    "vip",60,"friend",50,"member",40,"guest",10);
  // Paper presentation defaults (lotus-world config.yml presentation.*)
  static final String SIDEBAR_TITLE="&d&l✦ LOTUS ✦";
  static final String TAB_HEADER="&d&l✦ LOTUS ✦";
  static final Set<String> RTP_BAD_BIOME=Set.of("ocean","deep_ocean",
    "river","frozen_ocean","deep_dark","lush_caves","dripstone_caves");
  record Claim(UUID owner,String ownerName,String dim,WorldMath.ClaimBox box,long cost){}
  record Tpa(UUID from,String fromName,long expiry){}
  final Map<UUID,BlockPos[]> sel=new ConcurrentHashMap<>();
  final Map<UUID,String> selDim=new ConcurrentHashMap<>();
  final Map<UUID,Tpa> tpa=new ConcurrentHashMap<>(); // key = target
  final Map<UUID,Long> rtpAt=new ConcurrentHashMap<>(),backAt=new ConcurrentHashMap<>(),
    homeAt=new ConcurrentHashMap<>(),tpaAt=new ConcurrentHashMap<>();
  record RtpPending(long deadlineTick,double x,double y,double z,
    float health,String dim){}
  final Map<UUID,RtpPending> rtpPending=new ConcurrentHashMap<>();
  final List<Claim> claims=new CopyOnWriteArrayList<>(); // online players' claims
  final Random random=new Random(); long ticks;

  static Data serverKv(){return Data.of(new UUID(0,0));} // lobby/spawn points
  static String loc(ServerPlayer p){return p.level().dimension().identifier()+"|"
    +p.getX()+"|"+p.getY()+"|"+p.getZ()+"|"+p.getYRot()+"|"+p.getXRot();}
  static String[] parseLoc(String s){return s==null?null:s.split("\\|");}
  boolean teleport(ServerPlayer p,String s,boolean saveBack){
    String[] a=parseLoc(s); if(a==null||a.length<6)return false;
    if(Lotus.server==null)return false;
    ServerLevel lvl=Lotus.server.getLevel(ResourceKey.create(
      net.minecraft.core.registries.Registries.DIMENSION,Identifier.parse(a[0])));
    if(lvl==null)return false;
    if(saveBack){Data.of(p.getUUID()).set("world.back",loc(p));
      Data.of(p.getUUID()).setLong("world.back.at",System.currentTimeMillis());}
    try{return p.teleportTo(lvl,Double.parseDouble(a[1]),Double.parseDouble(a[2]),
      Double.parseDouble(a[3]),Set.of(),Float.parseFloat(a[4]),Float.parseFloat(a[5]),false);}
    catch(Exception e){return false;}}
  String spawnLoc(){String s=serverKv().get("world.spawn",null); if(s!=null)return s;
    if(Lotus.server==null)return null; var r=Lotus.server.getRespawnData();
    return r.dimension().identifier()+"|"+(r.pos().getX()+.5)+"|"+r.pos().getY()
      +"|"+(r.pos().getZ()+.5)+"|"+r.yaw()+"|"+r.pitch();}
  String lobbyLoc(){String s=serverKv().get("world.lobby",null);
    if(s!=null)return s;
    String cfg=Cfg.get("lobby.spawn","");
    return cfg!=null&&!cfg.isBlank()?cfg:spawnLoc();}

  // ---- claims (per-player KV "world.claims": dim,minX,minZ,maxX,maxZ,cost;...) ----
  List<Claim> ownClaims(ServerPlayer p){
    List<Claim> out=new ArrayList<>();
    String s=Data.of(p.getUUID()).get("world.claims","");
    for(String e:s.split(";")){if(e.isBlank())continue; String[] a=e.split(",");
      if(a.length<6)continue;
      try{out.add(new Claim(p.getUUID(),p.getScoreboardName(),a[0],
        new WorldMath.ClaimBox(Integer.parseInt(a[1]),Integer.parseInt(a[2]),
          Integer.parseInt(a[3]),Integer.parseInt(a[4])),Long.parseLong(a[5])));}
      catch(Exception ignored){}}
    return out;}
  void saveClaims(ServerPlayer p,List<Claim> list){
    StringBuilder b=new StringBuilder();
    for(Claim c:list){if(b.length()>0)b.append(';');
      b.append(c.dim()).append(',').append(c.box().minX).append(',').append(c.box().minZ)
       .append(',').append(c.box().maxX).append(',').append(c.box().maxZ)
       .append(',').append(c.cost());}
    Data.of(p.getUUID()).set("world.claims",b.toString());
    claims.removeIf(c->c.owner().equals(p.getUUID())); claims.addAll(list);
    saveRegistry();}
  /** Server-wide registry so offline owners stay protected and new
   *  claims cannot overlap theirs. Format per claim:
   *  ownerUuid|ownerName|dim|minX|minZ|maxX|maxZ|cost ; separated. */
  void saveRegistry(){
    StringBuilder b=new StringBuilder();
    for(Claim c:claims){if(b.length()>0)b.append(';');
      b.append(c.owner()).append('|').append(c.ownerName()).append('|')
       .append(c.dim()).append('|').append(c.box().minX).append('|')
       .append(c.box().minZ).append('|').append(c.box().maxX).append('|')
       .append(c.box().maxZ).append('|').append(c.cost());}
    serverKv().set("world.claims.all",b.toString());}
  public void onStart(MinecraftServer s){
    claims.clear();
    String raw=serverKv().get("world.claims.all","");
    for(String e:raw.split(";")){if(e.isBlank())continue;
      String[] a=e.split("\\|"); if(a.length<8)continue;
      try{claims.add(new Claim(UUID.fromString(a[0]),a[1],a[2],
        new WorldMath.ClaimBox(Integer.parseInt(a[3]),Integer.parseInt(a[4]),
          Integer.parseInt(a[5]),Integer.parseInt(a[6])),Long.parseLong(a[7])));}
      catch(Exception ignored){}}}
  // ---- trust (per owner, applies to all their claims) ----
  static Set<UUID> trusted(UUID owner){
    Set<UUID> out=new HashSet<>();
    for(String e:Data.of(owner).get("world.trust","").split(","))
      if(!e.isBlank())try{out.add(UUID.fromString(e.trim()));}catch(Exception ignored){}
    return out;}
  static void setTrusted(UUID owner,Set<UUID> set){
    StringBuilder b=new StringBuilder();
    for(UUID u:set){if(b.length()>0)b.append(',');b.append(u);}
    Data.of(owner).set("world.trust",b.toString());}
  // ---- protection API ----
  boolean inLobby(String dim,int x,int z){
    if(!Cfg.feat("lobby"))return false;
    String[] l=parseLoc(lobbyLoc());
    if(l==null||!l[0].equals(dim))return false;
    double dx=x+.5-Double.parseDouble(l[1]),dz=z+.5-Double.parseDouble(l[3]);
    int r=lobbyRadius(); return dx*dx+dz*dz<=r*(double)r;}
  public String protectionKey(String dim,BlockPos pos){
    if(Cfg.feat("claim")){
      Claim c=claimAt(dim,pos.getX(),pos.getZ());
      if(c!=null)return "claim:"+c.owner();}
    if(inLobby(dim,pos.getX(),pos.getZ())
        &&(protection("explosions")||protection("pistons")))return "lobby";
    return null;}
  public boolean isProtected(String dim,BlockPos pos){
    return protectionKey(dim,pos)!=null;}
  public boolean canModify(ServerPlayer p,String dim,BlockPos pos){
    return canModify(p,dim,pos,"interact");}
  /** Action-aware: lobby toggles per action (break/place/interact/
   *  bucket/pvp/mob-damage); claims owner/trusted/bypass. Op only
   *  bypasses the lobby when lobby.op-bypass is on (Paper). */
  public boolean canModify(ServerPlayer p,String dim,BlockPos pos,String action){
    if(Cfg.feat("claim")){
      Claim c=claimAt(dim,pos.getX(),pos.getZ());
      if(c!=null)return c.owner().equals(p.getUUID())
        ||trusted(c.owner()).contains(p.getUUID())
        ||Cfg.bool("claim.admin-bypass",true)
          &&Perm.has(p,Perm.CLAIM_BYPASS);}
    if(inLobby(dim,pos.getX(),pos.getZ())){
      if(lobbyBypass(p))return true;
      String key=switch(action==null?"interact":action){
        case "break","place","interact","bucket","pvp","mob-damage"->action;
        default->"interact";};
      return !protection(key);}
    return true;}
  /** Victim-side lobby damage protection (fall/mob/environment). */
  public void onDamage(Fx.Dmg d){
    if(!(d.victim instanceof ServerPlayer victim))return;
    String dim=victim.level().dimension().identifier().toString();
    BlockPos pos=victim.blockPosition();
    if(!inLobby(dim,pos.getX(),pos.getZ()))return;
    if(lobbyBypass(victim))return;
    String key=d.fall()?"fall-damage"
      :d.source.getEntity() instanceof net.minecraft.world.entity.LivingEntity
        ?"mob-damage":"environment-damage";
    if(protection(key))d.cancelled=true;}
  // ---- lobby environment toggles (Paper WorldListeners parity) ----
  // fluid/fire/mob-spawn/item-drop/item-pickup were stored by the
  // wizard but never enforced on the mod; each now traces to a
  // loader hook/mixin cancel (Fabric mixins, NeoForge events +
  // fluid/fire mixins). Claim fluid/fire/pickup ride the same
  // hooks with Paper claim.* defaults.
  public boolean flowBlocked(net.minecraft.world.level.Level lvl,
      BlockPos from,BlockPos to,String kind){
    String dim=lvl.dimension().identifier().toString();
    boolean fire="fire".equals(kind);
    if(protection(fire?"fire":"fluid")
        &&inLobby(dim,to.getX(),to.getZ())
        &&!inLobby(dim,from.getX(),from.getZ()))return true;
    if(Cfg.feat("claim")&&Cfg.bool(
        fire?"claim.fire-protection":"claim.fluid-protection",true)){
      Claim toClaim=claimAt(dim,to.getX(),to.getZ());
      if(toClaim!=null){
        Claim fromClaim=claimAt(dim,from.getX(),from.getZ());
        if(fromClaim!=toClaim)return true;}}
    return false;}
  public boolean fireBlockedAt(net.minecraft.world.level.Level lvl,
      BlockPos pos){
    String dim=lvl.dimension().identifier().toString();
    if(protection("fire")&&inLobby(dim,pos.getX(),pos.getZ()))return true;
    return Cfg.feat("claim")&&Cfg.bool("claim.fire-protection",true)
      &&claimAt(dim,pos.getX(),pos.getZ())!=null;}
  public boolean mobSpawnBlocked(net.minecraft.world.level.Level lvl,
      BlockPos pos){
    String dim=lvl.dimension().identifier().toString();
    if(protection("mob-spawn")&&Cfg.bool("lobby.block-mob-spawn",true)
        &&inLobby(dim,pos.getX(),pos.getZ()))return true;
    return Cfg.feat("claim")&&Cfg.bool("claim.block-mob-spawn",false)
      &&claimAt(dim,pos.getX(),pos.getZ())!=null;}
  public boolean itemDropBlocked(ServerPlayer p){
    String dim=p.level().dimension().identifier().toString();
    return protection("item-drop")&&!lobbyBypass(p)
      &&inLobby(dim,p.blockPosition().getX(),p.blockPosition().getZ());}
  public boolean itemPickupBlocked(ServerPlayer p,BlockPos pos){
    String dim=p.level().dimension().identifier().toString();
    if(protection("item-pickup")&&!lobbyBypass(p)
        &&inLobby(dim,pos.getX(),pos.getZ()))return true;
    // Dropped items inside a claim belong to the claim (Paper).
    return Cfg.feat("claim")
      &&claimAt(dim,pos.getX(),pos.getZ())!=null
      &&!canModify(p,dim,pos,"interact");}
  /** Deny message for a protected position (claim owner / lobby). */
  public String denyText(ServerPlayer p,BlockPos pos){
    String dim=p.level().dimension().identifier().toString();
    Claim c=Cfg.feat("claim")?claimAt(dim,pos.getX(),pos.getZ()):null;
    if(c!=null)return Cfg.msg("claim-denied","owner",c.ownerName());
    return Cfg.msg("lobby-denied");}
  Claim claimAt(String dim,int x,int z){
    for(Claim c:claims)if(c.dim().equals(dim)&&c.box().contains(x,z))return c;
    return null;}

  // ---- Presentation parity with Paper: sidebar, tab, nametag, chat ----
  // Vanilla scoreboard is global, so the per-player sidebar is sent as
  // fake objective/score packets to each viewer only (own purse/level/
  // ping). Tab + above-head nametag use one global team per player:
  // prefix "&b[level] [RANK] &f", team name encodes rank weight + level
  // so vanilla tab sorting puts owner first, then rank, then level.
  final Map<UUID,List<String>> lastSidebar=new ConcurrentHashMap<>();
  final Map<UUID,String> lastTeam=new ConcurrentHashMap<>();
  final Set<UUID> sidebarPending=ConcurrentHashMap.newKeySet();

  static String rankOf(ServerPlayer p){
    String r=Data.of(p.getUUID()).get("rank",null);
    if(r!=null){r=r.toLowerCase(Locale.ROOT); if(RANKS.containsKey(r))return r;}
    return Lotus.isOp(p)?"admin":"guest";}
  static String rankPrefix(ServerPlayer p){return RANKS.get(rankOf(p));}
  static int levelOf(ServerPlayer p){return CoreModule.levelOf(p);}
  static String identity(ServerPlayer p){
    return "&b["+levelOf(p)+"] "+rankPrefix(p)+" &f"+p.getScoreboardName();}
  String worldLabel(ServerPlayer p){
    String dim=p.level().dimension().identifier().toString();
    if(inLobby(dim,p.blockPosition().getX(),p.blockPosition().getZ()))
      return "Lobby";
    return WorldMath.worldDisplayName(dim);}
  // Shared Fabric-style design: WorldMath.sidebarTemplate, the
  // same lines/order/colours as Paper (config-overridable here
  // via presentation.sidebar-lines too).
  List<String> sidebarLines(ServerPlayer p){
    Data d=Data.of(p.getUUID());
    int online=Lotus.server==null?1:Lotus.server.getPlayerList().getPlayers().size();
    int ping=0; try{ping=p.connection.latency();}catch(Exception ignored){}
    ZoneId zone;try{zone=ZoneId.of(Cfg.get("daily.timezone","UTC"));}
    catch(Exception e){zone=ZoneId.of("UTC");}
    long today=LocalDate.now(zone).toEpochDay();
    // Sidebar clock zone (Paper presentation.timezone), separate
    // from daily.timezone; bad value falls back to UTC here.
    ZoneId presZone;try{presZone=ZoneId.of(
      Cfg.get("presentation.timezone","Asia/Tehran"));}
    catch(Exception e){presZone=ZoneOffset.UTC;}
    ZonedDateTime now=ZonedDateTime.now(presZone);
    Map<String,String> v=new HashMap<>();
    v.put("date",now.format(java.time.format.DateTimeFormatter
      .ofPattern("d MMM yyyy",Locale.ENGLISH)));
    v.put("time",now.format(java.time.format.DateTimeFormatter
      .ofPattern("HH:mm",Locale.ENGLISH)));
    v.put("world",worldLabel(p));
    v.put("coins",CoinMath.formatCompact(d.coins()));
    v.put("coins_exact",CoinMath.format(d.coins()));
    v.put("coins_sidebar",WorldMath.sidebarPurse(d.coins()));
    v.put("level",Integer.toString(levelOf(p)));
    v.put("rank",rankPrefix(p));
    v.put("online",Integer.toString(online));
    v.put("ping",Integer.toString(ping));
    v.put("ping_colored",WorldMath.pingColored(ping));
    v.put("difficulty",Cfg.difficulty().preset);
    v.put("name",p.getScoreboardName());
    boolean dailyClaimed=d.getLong("world.daily.last",-99999)==today;
    v.put("daily",dailyClaimed
      ?"&7Claimed &8· &fstreak "+d.getLong("world.daily.streak",0)
      :"&aReady");
    v.put("objective",dailyClaimed
      ?"&7✦ Daily claimed &8· &fstreak "+d.getLong("world.daily.streak",0)
      :"&6&l✦ Daily reward ready");
    List<String> template=Cfg.list("presentation.sidebar-lines",
      WorldMath.sidebarTemplate());
    List<String> out=new ArrayList<>();
    for(String line:template.subList(0,Math.min(15,template.size())))
      out.add(WorldMath.renderPlaceholders(line,v));
    return out;}
  static Objective fakeObjective(){
    return new Objective(new Scoreboard(),"lotus",
      net.minecraft.world.scores.criteria.ObjectiveCriteria.DUMMY,
      Txt.c(Cfg.get("presentation.sidebar-title",SIDEBAR_TITLE)),
      net.minecraft.world.scores.criteria.ObjectiveCriteria.RenderType.INTEGER,
      false,BlankFormat.INSTANCE);}
  void updateSidebar(ServerPlayer p){
    boolean on=Cfg.feat("sidebar")&&!"off".equals(Data.of(p.getUUID()).get("presentation.sidebar","on"));
    if(!on){if(lastSidebar.remove(p.getUUID())!=null)
      p.connection.send(new ClientboundSetObjectivePacket(fakeObjective(),
        ClientboundSetObjectivePacket.METHOD_REMOVE)); return;}
    List<String> lines=sidebarLines(p);
    boolean init=sidebarPending.remove(p.getUUID());
    List<String> prev=lastSidebar.get(p.getUUID());
    if(init||prev==null){
      p.connection.send(new ClientboundSetObjectivePacket(fakeObjective(),
        ClientboundSetObjectivePacket.METHOD_ADD));
      p.connection.send(new ClientboundSetDisplayObjectivePacket(
        DisplaySlot.SIDEBAR,fakeObjective()));
      prev=null;}
    if(lines.equals(prev))return;
    if(prev!=null)for(int i=lines.size();i<prev.size();i++)
      p.connection.send(new ClientboundResetScorePacket(
        "lotus_line_"+i,"lotus"));
    for(int i=0;i<lines.size();i++){
      if(prev!=null&&i<prev.size()&&lines.get(i).equals(prev.get(i)))continue;
      String line=lines.get(i).isEmpty()?" ":lines.get(i);
      p.connection.send(new ClientboundSetScorePacket("lotus_line_"+i,"lotus",
        lines.size()-i,Optional.of(Txt.c(line)),Optional.of(BlankFormat.INSTANCE)));}
    lastSidebar.put(p.getUUID(),lines);}
  void updateTeam(ServerPlayer p){
    if(Lotus.server==null)return;
    Scoreboard sb=Lotus.server.getScoreboard();
    int weight=RANK_WEIGHT.getOrDefault(rankOf(p),10);
    // Tab sorts by team name: owner (weight 100) first, higher level first.
    String name=String.format(Locale.ROOT,"lotus_%03d_%03d_%s",100-weight,
      120-levelOf(p),p.getScoreboardName().toLowerCase(Locale.ROOT)
        .replaceAll("[^a-z0-9_]","_"));
    PlayerTeam t=sb.getPlayerTeam(name); if(t==null)t=sb.addPlayerTeam(name);
    t.setPlayerPrefix(Txt.c("&b["+levelOf(p)+"] "+rankPrefix(p)+" &f"));
    t.setPlayerSuffix(Component.empty());
    t.setColor(Optional.of(TeamColor.WHITE));
    String old=lastTeam.put(p.getUUID(),name);
    if(old!=null&&!old.equals(name)){
      PlayerTeam ot=sb.getPlayerTeam(old);
      if(ot!=null){sb.removePlayerFromTeam(p.getScoreboardName(),ot);
        if(ot.getPlayers().isEmpty())sb.removePlayerTeam(ot);}}
    // Drop stale pre-parity teams (lotus_p_<name>) holding this player.
    for(PlayerTeam ot:new ArrayList<>(sb.getPlayerTeams()))
      if(ot.getName().startsWith("lotus_p_")
          &&ot.getPlayers().contains(p.getScoreboardName())){
        sb.removePlayerFromTeam(p.getScoreboardName(),ot);
        if(ot.getPlayers().isEmpty())sb.removePlayerTeam(ot);}
    sb.addPlayerToTeam(p.getScoreboardName(),t);}
  void updateTab(ServerPlayer p){
    int online=Lotus.server==null?1:Lotus.server.getPlayerList().getPlayers().size();
    p.connection.send(new ClientboundTabListPacket(Txt.c(TAB_HEADER),
      Txt.c("&7Online: &a"+online)));}
  void refreshPresentation(ServerPlayer p){
    try{if(Cfg.feat("tab")){updateTeam(p); updateTab(p);}
      updateSidebar(p);}catch(Exception ignored){}}

  public boolean onChat(ServerPlayer p,String message){
    if(!Cfg.feat("chat"))return false;
    if(message==null||message.isBlank())return false;
    // Paper chat-format; message literal so & codes in chat stay plain.
    Lotus.broadcast(Txt.c(identity(p)+"&7: &f")
      .append(Component.literal(message)));
    return true;}
  public boolean onGameMessage(MinecraftServer s,Component message,boolean overlay){
    if(overlay||!(message.getContents() instanceof TranslatableContents tc))
      return true;
    String key=tc.getKey();
    boolean join=key.equals("multiplayer.player.joined")
      ||key.equals("multiplayer.player.joined.renamed");
    boolean leave=key.equals("multiplayer.player.left");
    boolean death=key.startsWith("death.");
    if(!join&&!leave&&!death)return true;
    Object[] args=tc.getArgs();
    if(args.length==0)return true;
    String name=args[0] instanceof Component c?c.getString():String.valueOf(args[0]);
    ServerPlayer p=s.getPlayerList().getPlayerByName(name);
    if(p==null)return true; // unknown player: keep vanilla line
    if(join){if(!Cfg.feat("welcome"))return true;
      Lotus.broadcast(Txt.c(Cfg.msg("join","identity",identity(p))));}
    else if(leave){if(!Cfg.feat("welcome"))return true;
      Lotus.broadcast(Txt.c(Cfg.msg("leave","identity",identity(p))));}
    else{if(!Cfg.feat("death-messages"))return true;String detail=message.getString();
      if(detail.startsWith(name))detail=detail.substring(name.length()).trim();
      Lotus.broadcast(Txt.c(Cfg.msg("death","identity",identity(p),"detail",detail)));}
    return false;}
  public void onQuit(ServerPlayer p){
    lastSidebar.remove(p.getUUID()); sidebarPending.remove(p.getUUID());
    String team=lastTeam.remove(p.getUUID());
    if(team!=null&&Lotus.server!=null){
      Scoreboard sb=Lotus.server.getScoreboard();
      PlayerTeam t=sb.getPlayerTeam(team);
      if(t!=null){sb.removePlayerFromTeam(p.getScoreboardName(),t);
        if(t.getPlayers().isEmpty())sb.removePlayerTeam(t);}}}

  public void onJoin(ServerPlayer p){
    saveClaims(p,ownClaims(p)); // load into registry
    Data d=Data.of(p.getUUID());
    boolean first=d.get("world.joined",null)==null;
    if(first){d.set("world.joined","1");
      if(Cfg.feat("starter-kit")){
        List<String> kit=Cfg.list("lobby.starter-kit",List.of());
        if(kit.isEmpty())for(String[] k:KIT)
          It.give(p,It.make(k[0],Integer.parseInt(k[1]),null));
        else for(String entry:kit){
          if(entry==null)continue;
          String[] a=entry.split(":");
          int amount=1;
          if(a.length>1)try{amount=Math.max(1,Math.min(64,
            Integer.parseInt(a[a.length-1].trim())));}catch(Exception ignored){}
          String mat=a.length>1
            ?String.join(":",Arrays.copyOf(a,a.length-1)):a[0];
          It.give(p,It.make(mat.trim().toLowerCase(Locale.ROOT),amount,null));}}}
    if(Cfg.feat("lobby")&&Cfg.bool("lobby.join-to-lobby",true)
        &&serverKv().get("world.lobby",null)!=null)
      teleport(p,lobbyLoc(),false);
    ensureLobbyEntities();
    // One welcome block, once per session (Lotus.join dedupes).
    if(Cfg.feat("welcome"))
      Lotus.msg(p,Cfg.msg("welcome","player",p.getScoreboardName()));
    Lotus.msg(p,"&fPurse: &6"+CoinMath.formatCompact(d.coins())
      +" Coins &7· &fLevel: &b["+levelOf(p)+"] &7· &fRank: "+rankPrefix(p));
    sidebarPending.add(p.getUUID()); lastSidebar.remove(p.getUUID());
    refreshPresentation(p);}
  public void onDeath(ServerPlayer p){Data.of(p.getUUID()).set("world.back",loc(p));
    Data.of(p.getUUID()).setLong("world.back.at",System.currentTimeMillis());}
  public void onTick(MinecraftServer s){
    ticks++;
    if(!rtpPending.isEmpty())tickRtpWarmup(s);
    // Sidebar/tab/team refresh every 40 ticks (Paper intervals.sidebar-ticks);
    // a fresh join refreshes next tick so the fake objective lands after
    // vanilla scoreboard sync.
    boolean due=ticks%40==0;
    if(due){long now=System.currentTimeMillis();
      tpa.entrySet().removeIf(e->e.getValue().expiry()<now);}
    if(due||!sidebarPending.isEmpty())
      for(ServerPlayer p:s.getPlayerList().getPlayers())
        if(due||sidebarPending.contains(p.getUUID()))refreshPresentation(p);
    if(ticks%10==0)freezeCrossBoundaryHoppers(s);
    if(ticks%20==0&&Cfg.feat("lobby")){
      if(protection("hunger"))
        for(ServerPlayer p:s.getPlayerList().getPlayers()){
          String dim=p.level().dimension().identifier().toString();
          if(inLobby(dim,p.blockPosition().getX(),p.blockPosition().getZ()))
            p.getFoodData().setFoodLevel(20);}
      if(Cfg.bool("lobby.particles.enabled",true)){
        ServerLevel lvl=lobbyLevel();String[] l=parseLoc(lobbyLoc());
        if(lvl!=null&&l!=null){
          double cx=Double.parseDouble(l[1]),cy=Double.parseDouble(l[2]),
            cz=Double.parseDouble(l[3]);
          double r=Cfg.dbl("lobby.npc-ring-radius",6.0);
          for(int i=0;i<12;i++){
            double a=(ticks/20.0+i/12.0)*Math.PI*2;
            lvl.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD,
              cx+Math.cos(a)*r,cy+1.2,cz+Math.sin(a)*r,1,0,0,0,0);}}}}}
  /** Hoppers may move items inside one protection zone (owner's own
   *  storage) but never across a claim/lobby boundary, and never in
   *  the lobby. Frozen by holding the transfer cooldown. Scans block
   *  entities in loaded chunks around online players only. */
  void freezeCrossBoundaryHoppers(MinecraftServer s){
    if(claims.isEmpty()&&!Cfg.feat("lobby"))return;
    Set<String> seen=new HashSet<>();
    for(ServerPlayer p:s.getPlayerList().getPlayers()){
      ServerLevel lvl=p.level();
      int pcx=p.blockPosition().getX()>>4,pcz=p.blockPosition().getZ()>>4;
      for(int cx=pcx-2;cx<=pcx+2;cx++)for(int cz=pcz-2;cz<=pcz+2;cz++){
        var chunk=lvl.getChunkSource().getChunkNow(cx,cz);
        if(chunk==null)continue;
        for(var e:chunk.getBlockEntities().entrySet()){
          if(!(e.getValue() instanceof net.minecraft.world.level.block.entity.HopperBlockEntity h))continue;
          BlockPos pos=e.getKey();
          if(!seen.add(lvl.dimension().identifier()+"|"+pos))continue;
          String dim=lvl.dimension().identifier().toString();
          String here=protectionKey(dim,pos);
          var facing=lvl.getBlockState(pos).getOptionalValue(
            net.minecraft.world.level.block.HopperBlock.FACING).orElse(null);
          String dest=facing==null?here:protectionKey(dim,pos.relative(facing));
          boolean freeze="lobby".equals(here)||!Objects.equals(here,dest);
          if(freeze)try{
            var f=h.getClass().getDeclaredField("cooldownTime");
            f.setAccessible(true); f.setInt(h,20);
          }catch(Exception ignored){}}}}}
  public void onBlockBreak(ServerPlayer p,String blockId){
    // Enforcement happens in the loader hooks before the break;
    // this notify hook stays silent (no warn spam).
  }

  int run(CommandContext<CommandSourceStack> c,Consumer<ServerPlayer> f){
    ServerPlayer p=c.getSource().getPlayer();
    if(p==null){c.getSource().sendFailure(Txt.c("&cPlayer-only command."));return 0;}
    f.accept(p); return 1;}
  static com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> lit(String n){
    return Commands.literal(n);}

  public void commands(CommandDispatcher<CommandSourceStack> d){
    d.register(worldNode());
    // Short aliases (Paper commands.short-aliases)
    if(!Cfg.shortAliases())return;
    for(String a:new String[]{"lobby","spawn","rtp","rtpback","home","sethome",
        "delhome","back","tpa","tpaccept","tpdeny","daily","rules","claim","boss"})
      d.register(lit(a).redirect(d.getRoot().getChild("lotus").getChild(a)));
    d.register(lit("lotusworld").redirect(
      d.getRoot().getChild("lotus").getChild("world")));
  }
  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> worldNode(){
    return lit("lotus")
      .then(lobbyNode())
      .then(worldAdminNode())
      .then(lit("boss").executes(c->run(c,this::bossGui)))
      .then(lit("admin").then(claimAdminNode()).then(bossAdminNode()))
      .then(lit("spawn").executes(c->run(c,p->{
          if(teleport(p,spawnLoc(),true))Lotus.msg(p,"&a&l✦ Spawn");
          else Lotus.msg(p,"&c✖ No spawn set.");}))
        .then(lit("set").requires(Cmd.perm(Perm.WORLD_ADMIN))
          .executes(c->run(c,p->{
          if(!Perm.require(p,Perm.WORLD_ADMIN))return;
          serverKv().set("world.spawn",loc(p)); Lotus.msg(p,"&a✔ Survival spawn set here.");}))))
      .then(lit("rtp").executes(c->run(c,this::rtp)))
      .then(lit("home").executes(c->run(c,p->home(p,"home")))
        .then(Cmd.word("name","home")
          .executes(c->run(c,p->home(p,StringArgumentType.getString(c,"name"))))))
      .then(lit("sethome").executes(c->run(c,p->sethome(p,"home")))
        .then(Cmd.word("name","home")
          .executes(c->run(c,p->sethome(p,StringArgumentType.getString(c,"name"))))))
      .then(lit("delhome").executes(c->run(c,p->delHome(p,"home")))
        .then(Cmd.word("name","home")
        .executes(c->run(c,p->{String n=StringArgumentType.getString(c,"name")
          .toLowerCase(Locale.ROOT); Data dd=Data.of(p.getUUID());
          if(dd.get("world.home."+n,null)==null)Lotus.msg(p,"&c✖ No home &f"+n);
          else{dd.set("world.home."+n,null);Lotus.msg(p,"&a✔ Home &f"+n+" &adeleted");}}))))
      .then(lit("back").executes(c->run(c,this::backCmd)))
      .then(lit("rtpback").executes(c->run(c,this::backCmd)))
      .then(lit("tpa").executes(c->run(c,p->Lotus.msg(p,"&e/lotus tpa &7<player>")))
        .then(Cmd.player()
        .executes(c->run(c,p->{
          if(!worldGate(p,"tpa"))return;
          String n=StringArgumentType.getString(c,"player");
          ServerPlayer t=Lotus.playerByName(n);
          if(t==null){Lotus.msg(p,"&c✖ Not online: &f"+n);return;}
          if(t.getUUID().equals(p.getUUID())){Lotus.msg(p,"&eAlready here.");return;}
          long tpaCdMs=Math.max(0,Cfg.lng("tpa.cooldown-seconds",0))*1000L;
          long tpaLeft=WorldMath.cooldownRemaining(
            tpaAt.getOrDefault(p.getUUID(),0L),System.currentTimeMillis(),tpaCdMs);
          if(tpaLeft>0&&!Lotus.isOp(p)){Lotus.msg(p,"&cTPA cooldown: &f"
            +WorldMath.cooldownSeconds(tpaLeft)+"s");return;}
          tpaAt.put(p.getUUID(),System.currentTimeMillis());
          long tpaTimeoutMs=Math.max(0,Cfg.lng("tpa.timeout-seconds",60))*1000L;
          tpa.put(t.getUUID(),new Tpa(p.getUUID(),p.getScoreboardName(),
            System.currentTimeMillis()+tpaTimeoutMs));
          Lotus.msg(p,"&a✔ Request sent: &f"+t.getScoreboardName());
          Lotus.msg(t,"&f"+p.getScoreboardName()+" &fwants to teleport &7· &a/lotus tpaccept &7· &c/lotus tpdeny");}))))
      .then(lit("tpaccept").executes(c->run(c,p->{
          Tpa r=tpa.remove(p.getUUID());
          if(r==null||r.expiry()<System.currentTimeMillis()){
            Lotus.msg(p,"&eNo pending request.");return;}
          ServerPlayer from=Lotus.server==null?null
            :Lotus.server.getPlayerList().getPlayer(r.from());
          if(from==null){Lotus.msg(p,"&c✖ Not online: &f"+r.fromName());return;}
          if(teleport(from,loc(p),true)){
            Lotus.msg(p,"&a✔ &f"+r.fromName()+" &ateleported to you");
            Lotus.msg(from,"&a&l✦ &f"+p.getScoreboardName());}})))
      .then(lit("tpdeny").executes(c->run(c,p->{
          Tpa r=tpa.remove(p.getUUID());
          if(r==null){Lotus.msg(p,"&eNo pending request.");return;}
          Lotus.msg(p,"&e✔ Request denied.");
          ServerPlayer from=Lotus.server==null?null
            :Lotus.server.getPlayerList().getPlayer(r.from());
          if(from!=null)Lotus.msg(from,"&c✖ &f"+p.getScoreboardName()+" &cdenied teleport.");})))
      .then(lit("sidebar")
        .then(lit("on").executes(c->run(c,p->sidebarToggle(p,true))))
        .then(lit("off").executes(c->run(c,p->sidebarToggle(p,false))))
        .executes(c->run(c,p->sidebarToggle(p,
          "off".equals(Data.of(p.getUUID()).get("presentation.sidebar","on"))))))
      .then(lit("rank")
        .then(Cmd.player()
          .executes(c->{String n=StringArgumentType.getString(c,"player");
            ServerPlayer t=Lotus.playerByName(n);
            String r=t!=null?rankOf(t)
              :Data.of(offlineUuid(n)).get("rank","guest");
            c.getSource().sendSystemMessage(Txt.c("&f"+n+" &7· &fRank: "
              +RANKS.getOrDefault(r,"&7[GUEST]"))); return 1;})
          .then(Cmd.word("rank","owner","admin","vip","friend","member","guest")
            .executes(c->rankSet(c,StringArgumentType.getString(c,"player"),
              StringArgumentType.getString(c,"rank"))))))
      .then(lit("daily").executes(c->run(c,this::daily)))
      .then(lit("rules").executes(c->run(c,p->{
          if(!worldGate(p,"rules"))return;
          for(String r:Cfg.list("rules",List.of(RULES)))Lotus.msg(p,r);})))
      .then(lit("claim").executes(c->run(c,p->Lotus.msg(p,
          "&e/lotus claim &7<pos1|pos2|buy|info|list|remove|trust|untrust>")))
        .then(lit("pos1").executes(c->run(c,p->pos(p,0))))
        .then(lit("pos2").executes(c->run(c,p->pos(p,1))))
        .then(lit("buy").executes(c->run(c,this::claimBuy)))
        .then(lit("info").executes(c->run(c,this::claimInfo)))
        .then(lit("list").executes(c->run(c,p->{
          List<Claim> own=ownClaims(p);
          if(own.isEmpty())Lotus.msg(p,"&eNo claims yet.");
          for(int i=0;i<own.size();i++){Claim cl=own.get(i);
            Lotus.msg(p,"&f#"+(i+1)+" &b"+cl.dim()+" &7· &f"+cl.box().width()+"x"
              +cl.box().depth()+" &7· &6"+fmt(cl.cost())+" Coins");}})))
        .then(lit("remove").executes(c->run(c,this::claimRemove)))
        .then(lit("trust").executes(c->run(c,p->Lotus.msg(p,
            "&e/lotus claim trust &7<player> &7· trusted players can build in your claims")))
          .then(Cmd.player().executes(c->run(c,p->claimTrust(p,
            StringArgumentType.getString(c,"player"),true)))))
        .then(lit("untrust").then(Cmd.player().executes(c->run(c,p->claimTrust(p,
            StringArgumentType.getString(c,"player"),false))))));
  }
  void sidebarToggle(ServerPlayer p,boolean on){
    if(!worldGate(p,"sidebar"))return;
    Data.of(p.getUUID()).set("presentation.sidebar",on?"on":"off");
    if(on){sidebarPending.add(p.getUUID()); lastSidebar.remove(p.getUUID());}
    refreshPresentation(p);
    Lotus.msg(p,on?"&a✔ Sidebar on":"&eSidebar off &7· &e/lotus sidebar on");}
  static UUID offlineUuid(String name){
    return UUID.nameUUIDFromBytes(("OfflinePlayer:"+name)
      .getBytes(java.nio.charset.StandardCharsets.UTF_8));}
  int rankSet(CommandContext<CommandSourceStack> c,String name,String rank){
    if(!Perm.require(c.getSource(),Perm.WORLD_ADMIN))return 0;
    String r=rank.toLowerCase(Locale.ROOT);
    if(!RANKS.containsKey(r)){c.getSource().sendFailure(Txt.c(
      "&c✖ Rank: &fowner admin vip friend member guest")); return 0;}
    ServerPlayer t=Lotus.playerByName(name);
    Data.of(t!=null?t.getUUID():offlineUuid(name)).set("rank",r);
    if(t!=null)refreshPresentation(t);
    c.getSource().sendSystemMessage(Txt.c("&a✔ &f"+name+" &7· &fRank: "+RANKS.get(r)));
    return 1;}
  void pos(ServerPlayer p,int i){
    BlockPos[] a=sel.computeIfAbsent(p.getUUID(),k->new BlockPos[2]);
    a[i]=p.blockPosition();
    selDim.put(p.getUUID(),p.level().dimension().identifier().toString());
    Lotus.msg(p,"&a✔ &fpos"+(i+1)+" &aset &7· other corner, then &e/lotus claim buy");}
  void claimTrust(ServerPlayer p,String name,boolean add){
    ServerPlayer t=Lotus.playerByName(name);
    UUID id=t!=null?t.getUUID():offlineUuid(name);
    if(id.equals(p.getUUID())){Lotus.msg(p,"&eYou own your claims already.");return;}
    Set<UUID> set=trusted(p.getUUID());
    int trustLimit=(int)Math.max(0,Cfg.lng("claim.trust-limit",20));
    if(add&&!set.contains(id)&&set.size()>=trustLimit){
      Lotus.msg(p,"&c✖ Trust limit &f"+trustLimit);return;}
    boolean changed=add?set.add(id):set.remove(id);
    setTrusted(p.getUUID(),set);
    Lotus.msg(p,add?"&a✔ &f"+name+" &atrusted &7· can build in your claims"
      :"&e✔ &f"+name+" &euntrusted"+(changed?"":" &7(was not trusted)"));}
  void claimBuy(ServerPlayer p){
    if(!Perm.require(p,Perm.WORLD_USE))return;
    if(!Cfg.feat("claim")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    BlockPos[] a=sel.get(p.getUUID());
    if(a==null||a[0]==null||a[1]==null){
      Lotus.msg(p,"&c✖ Set corners: &e/lotus claim pos1 &c+ &e/lotus claim pos2");return;}
    String dim=selDim.get(p.getUUID());
    WorldMath.ClaimBox box=new WorldMath.ClaimBox(a[0].getX(),a[0].getZ(),
      a[1].getX(),a[1].getZ());
    String err=WorldMath.validateClaim(box,claimMin(),claimMax());
    if(err!=null){Lotus.msg(p,"too-small".equals(err)
      ?"&c✖ Too small &f"+box.width()+"x"+box.depth()+"&c, min &f"+claimMin()+"x"+claimMin()
      :"&c✖ Too big &f"+box.width()+"x"+box.depth()+"&c, max &f"+claimMax()+"x"+claimMax());return;}
    if(box.area()>claimMaxArea()){Lotus.msg(p,"&c✖ Too big &f"+box.area()+" blocks");return;}
    String dimPath=dim.contains(":")?dim.substring(dim.indexOf(':')+1):dim;
    for(String w:Cfg.list("claim.world-blacklist",List.of()))
      if(w!=null&&(w.equalsIgnoreCase(dim)||w.equalsIgnoreCase(dimPath)
        ||w.equalsIgnoreCase("world")&&dimPath.equals("overworld"))){
        Lotus.msg(p,"&c✖ Claims are blocked in this world");return;}
    String[] lobbyAt=parseLoc(lobbyLoc());
    if(Cfg.feat("lobby")&&lobbyAt!=null&&lobbyAt[0].equals(dim)
        &&box.intersectsCircleXZ(Double.parseDouble(lobbyAt[1]),
          Double.parseDouble(lobbyAt[3]),lobbyRadius())){
      Lotus.msg(p,"&c✖ Too close to the lobby");return;}
    List<Claim> own=ownClaims(p);
    if(own.size()>=claimMaxPer()){Lotus.msg(p,"&c✖ Claim limit &f"+claimMaxPer()
      +"&c. Remove one first.");return;}
    int separation=(int)Math.max(0,Cfg.lng("claim.separation-buffer",0));
    for(Claim c:claims)if(c.dim().equals(dim)&&(box.overlaps(c.box())
        ||separation>0&&box.overlapsBuffered(c.box(),separation))){
      Lotus.msg(p,"&c✖ Overlaps a claim.");return;}
    long cost=Cfg.scaleClaimCost(WorldMath.claimCost(box,claimCostPerBlock()));
    Data dd=Data.of(p.getUUID());
    if(!dd.take(cost)){Lotus.msg(p,"&c✖ Need &6"+fmt(cost)+" Coins&c, have &6"+fmt(dd.coins()));return;}
    own.add(new Claim(p.getUUID(),p.getScoreboardName(),dim,box,cost));
    saveClaims(p,own); sel.remove(p.getUUID());
    Lotus.msg(p,"&a✔ Claim &f#"+own.size()+" &7· &f"+box.width()+"x"+box.depth()
      +" &7· &f"+fmt(box.area())+" blocks &7· &c-"+fmt(cost)+" Coins &7· Bal &6"+fmt(dd.coins()));}
  void claimInfo(ServerPlayer p){
    String dim=p.level().dimension().identifier().toString();
    Claim c=claimAt(dim,p.blockPosition().getX(),p.blockPosition().getZ());
    if(c==null)Lotus.msg(p,"&eNo claim here. &e/lotus claim pos1&7, &epos2&7, &ebuy");
    else Lotus.msg(p,"&a&l✦ Claim &7· &f"+c.ownerName()+" &7· &f"+c.box().width()+"x"
      +c.box().depth()+" &7· &f"+fmt(c.box().area())+" blocks &7· &6"+fmt(c.cost())+" Coins");}
  void claimRemove(ServerPlayer p){
    String dim=p.level().dimension().identifier().toString();
    List<Claim> own=ownClaims(p);
    for(int i=0;i<own.size();i++){Claim c=own.get(i);
      if(c.dim().equals(dim)&&c.box().contains(p.blockPosition().getX(),
          p.blockPosition().getZ())){
        own.remove(i); saveClaims(p,own);
        long refund=WorldMath.claimRefund(c.cost(),claimRefundPct());
        Lotus.coins(p,refund,"claim refund");
        Lotus.msg(p,"&a✔ Claim removed &7· &a+"+fmt(refund)+" Coins");return;}}
    Lotus.msg(p,"&c✖ Stand in your claim first.");}
  void home(ServerPlayer p,String name){
    if(!Perm.require(p,Perm.WORLD_USE))return;
    if(!Cfg.feat("homes")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    String n=name.toLowerCase(Locale.ROOT);
    String s=Data.of(p.getUUID()).get("world.home."+n,null);
    if(s==null){Lotus.msg(p,"&c✖ No home &f"+n+" &7· &e/lotus sethome");return;}
    long homeCdMs=Math.max(0,Cfg.lng("homes.teleport-cooldown-seconds",0))*1000L;
    long homeLeft=WorldMath.cooldownRemaining(
      homeAt.getOrDefault(p.getUUID(),0L),System.currentTimeMillis(),homeCdMs);
    if(homeLeft>0&&!Lotus.isOp(p)){Lotus.msg(p,"&cHome cooldown: &f"
      +WorldMath.cooldownSeconds(homeLeft)+"s");return;}
    if(teleport(p,s,true)){homeAt.put(p.getUUID(),System.currentTimeMillis());
      Lotus.msg(p,"&a&l✦ Home &f"+n);}}
  void sethome(ServerPlayer p,String name){
    if(!Perm.require(p,Perm.WORLD_USE))return;
    if(!Cfg.feat("homes")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    String n=name.toLowerCase(Locale.ROOT);
    int nameMax=(int)Math.max(1,Cfg.lng("homes.name-max-length",16));
    if(!WorldMath.validHomeName(n,nameMax)){
      Lotus.msg(p,"&c✖ Name: &fa-z, 0-9, _ or -");return;}
    String dim=p.level().dimension().identifier().toString();
    String dimPath=p.level().dimension().identifier().getPath();
    for(String w:Cfg.list("homes.world-blacklist",List.of()))
      if(w!=null&&(w.equalsIgnoreCase(dim)||w.equalsIgnoreCase(dimPath)
        ||w.equalsIgnoreCase("world")&&dimPath.equals("overworld"))){
        Lotus.msg(p,"&c✖ Homes are blocked in this world");return;}
    if(!Cfg.bool("homes.allow-in-lobby",false)
        &&inLobby(dim,p.blockPosition().getX(),p.blockPosition().getZ())){
      Lotus.msg(p,"&c✖ Cannot set home in the lobby");return;}
    Data dd=Data.of(p.getUUID());
    long count=dd.keys().stream().filter(k->k.startsWith("world.home.")).count();
    int limit=Perm.homeLimit(p);
    if(dd.get("world.home."+n,null)==null&&count>=limit){
      Lotus.msg(p,"&c✖ Home limit &f"+limit);return;}
    dd.set("world.home."+n,loc(p));
    Lotus.msg(p,"&a✔ Home &f"+n+" &aset");}
  void delHome(ServerPlayer p,String name){
    String n=name.toLowerCase(Locale.ROOT); Data dd=Data.of(p.getUUID());
    if(dd.get("world.home."+n,null)==null)Lotus.msg(p,"&c✖ No home &f"+n);
    else{dd.set("world.home."+n,null);Lotus.msg(p,"&a✔ Home &f"+n+" &adeleted");}}
  /** /lotus back and /lotus rtpback: same Paper handler. */
  void backCmd(ServerPlayer p){
    if(!worldGate(p,"back"))return;
    long backCdMs=Math.max(0,Cfg.lng("back.cooldown-seconds",60))*1000L;
    long left=WorldMath.cooldownRemaining(backAt.getOrDefault(p.getUUID(),0L),
      System.currentTimeMillis(),backCdMs);
    if(left>0&&!Lotus.isOp(p)){Lotus.msg(p,"&cBack cooldown: &f"
      +WorldMath.cooldownSeconds(left)+"s");return;}
    Data dd=Data.of(p.getUUID()); String back=dd.get("world.back",null);
    if(back==null){Lotus.msg(p,"&c✖ Nowhere to go back.");return;}
    long expireS=Math.max(0,Cfg.lng("back.expire-seconds",0));
    long backSetAt=dd.getLong("world.back.at",0);
    if(expireS>0&&backSetAt>0
        &&System.currentTimeMillis()-backSetAt>expireS*1000L){
      Lotus.msg(p,"&c✖ Back point expired.");return;}
    String here=loc(p);
    if(teleport(p,back,false)){dd.set("world.back",here);
      dd.setLong("world.back.at",System.currentTimeMillis());
      backAt.put(p.getUUID(),System.currentTimeMillis());
      Lotus.msg(p,"&a&l✦ Back");}
    else Lotus.msg(p,"&c✖ Back point expired.");}
  void daily(ServerPlayer p){
    if(!Perm.require(p,Perm.WORLD_USE))return;
    if(!Cfg.feat("daily")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    Data dd=Data.of(p.getUUID());
    // Own claim streak (Paper): LotusSkills login streak is
    // separate and pays its own reward; this command still pays.
    ZoneId zone;try{zone=ZoneId.of(Cfg.get("daily.timezone","UTC"));}
    catch(Exception e){zone=ZoneOffset.UTC;}
    long today=LocalDate.now(zone).toEpochDay();
    int streak=WorldMath.nextStreak(dd.getLong("world.daily.last",-99999),today,
      (int)dd.getLong("world.daily.streak",0));
    if(streak<0){Lotus.msg(p,"&eDaily claimed &7· streak &f"
      +dd.getLong("world.daily.streak",0)+" days &7· tomorrow");return;}
    List<Long> rewards=new ArrayList<>();
    for(String s:Cfg.list("daily.rewards",List.of()))
      try{rewards.add(Long.parseLong(s.trim()));}catch(Exception ignored){}
    if(rewards.isEmpty())rewards=DAILY;
    Map<Integer,Long> table=new HashMap<>();
    for(int day:new int[]{14,21,30}){
      long v=Cfg.lng("daily.rewards-table."+day,-1);
      table.put(day,v>=0?v:DAILY_TABLE.get(day));}
    long reward=Cfg.scaleCoins(
      WorldMath.dailyRewardTable(table,rewards,streak));
    dd.setLong("world.daily.last",today); dd.setLong("world.daily.streak",streak);
    reward=Lotus.coins(p,reward,"daily");
    Lotus.msg(p,"&6&l✦ Daily &fDay "+streak+"&7: &6+"+fmt(reward)+" Coins");}
  void rtp(ServerPlayer p){
    if(!Perm.require(p,Perm.WORLD_USE))return;
    if(!Cfg.feat("rtp")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(rtpPending.containsKey(p.getUUID())){
      Lotus.msg(p,"&eAlready finding a spot...");return;}
    long left=WorldMath.cooldownRemaining(rtpAt.getOrDefault(p.getUUID(),0L),
      System.currentTimeMillis(),rtpCdMs());
    if(left>0&&!Lotus.isOp(p)){Lotus.msg(p,"&cRTP cooldown: &f"
      +WorldMath.formatDuration(WorldMath.cooldownSeconds(left)));return;}
    if(Lotus.server==null)return;
    rtpAt.put(p.getUUID(),System.currentTimeMillis());
    int warm=rtpWarmup();
    if(warm>0){
      rtpPending.put(p.getUUID(),new RtpPending(ticks+warm*20L,
        p.getX(),p.getY(),p.getZ(),p.getHealth(),
        p.level().dimension().identifier().toString()));
      Lotus.msg(p,"&d&l✦ RTP &fStand still &e"+warm
        +"s &7· move or hurt cancels");
    }else rtpSearch(p);}
  /** Stand-still warmup, Paper parity: move >1 or hurt cancels,
   *  cooldown refunded; actionbar countdown each second. */
  void tickRtpWarmup(MinecraftServer s){
    for(Map.Entry<UUID,RtpPending> e:new ArrayList<>(rtpPending.entrySet())){
      ServerPlayer p=s.getPlayerList().getPlayer(e.getKey());
      RtpPending w=e.getValue();
      if(p==null){rtpPending.remove(e.getKey());continue;}
      double dx=p.getX()-w.x(),dy=p.getY()-w.y(),dz=p.getZ()-w.z();
      boolean moved=!p.level().dimension().identifier().toString()
          .equals(w.dim())||dx*dx+dy*dy+dz*dz>1.0;
      if(moved||p.getHealth()<w.health()-0.01f||p.isDeadOrDying()){
        rtpPending.remove(e.getKey());rtpAt.remove(e.getKey());
        Lotus.msg(p,"&c✖ RTP cancelled &7· you moved or took damage");
        continue;}
      long remain=w.deadlineTick()-ticks;
      if(remain<=0){rtpPending.remove(e.getKey());rtpSearch(p);}
      else if(remain%20==0)p.sendSystemMessage(Txt.c(
        "&d✦ RTP &f"+(remain/20)+"s &7· stand still"),true);}}
  void rtpSearch(ServerPlayer p){
    String wantWorld=Cfg.get("rtp.world","world");
    ServerLevel lvl=null;
    for(ServerLevel candidate:Lotus.server.getAllLevels()){
      String dimId=candidate.dimension().identifier().toString();
      String path=candidate.dimension().identifier().getPath();
      if(wantWorld.equalsIgnoreCase(dimId)
          ||wantWorld.equalsIgnoreCase(path)
          ||wantWorld.equalsIgnoreCase("world")&&path.equals("overworld")
          ||wantWorld.equalsIgnoreCase("world_nether")&&path.equals("the_nether")
          ||wantWorld.equalsIgnoreCase("world_the_end")&&path.equals("the_end"))
        lvl=candidate;}
    if(lvl==null)lvl=p.level() instanceof ServerLevel sl?sl
      :Lotus.server.overworld();
    String dim=lvl.dimension().identifier().toString();
    String dimPath=lvl.dimension().identifier().getPath();
    for(String w:Cfg.list("rtp.world-blacklist",List.of()))
      if(w!=null&&(w.equalsIgnoreCase(dim)||w.equalsIgnoreCase(dimPath)
        ||w.equalsIgnoreCase("world")&&dimPath.equals("overworld"))){
        Lotus.msg(p,"&c✖ RTP is blocked in this world");
        rtpAt.remove(p.getUUID());return;}
    String[] sp=parseLoc(spawnLoc());
    boolean centerSpawn=Cfg.bool("rtp.center-on-spawn",true);
    int cx=centerSpawn?(sp==null?0:(int)Double.parseDouble(sp[1]))
        :(int)p.getX(),
        cz=centerSpawn?(sp==null?0:(int)Double.parseDouble(sp[3]))
        :(int)p.getZ();
    Set<String> biomeBad=new HashSet<>(),biomeOk=new HashSet<>(),
      groundBad=new HashSet<>();
    for(String s:Cfg.list("rtp.biome-blacklist",List.of()))
      if(s!=null)biomeBad.add(s.toLowerCase(Locale.ROOT)
        .replace("minecraft:",""));
    if(biomeBad.isEmpty())biomeBad.addAll(RTP_BAD_BIOME);
    for(String s:Cfg.list("rtp.biome-whitelist",List.of()))
      if(s!=null)biomeOk.add(s.toLowerCase(Locale.ROOT)
        .replace("minecraft:",""));
    for(String s:Cfg.list("rtp.ground-blacklist",List.of()))
      if(s!=null)groundBad.add(s.toLowerCase(Locale.ROOT)
        .replace("minecraft:",""));
    int radius=rtpRadius(),min=rtpMin(),max=rtpAttempts();
    int avoidPlayers=(int)Math.max(0,Math.min(10000,
      Cfg.lng("rtp.avoid-players-radius",32)));
    int maxSlope=(int)Math.max(0,Math.min(64,Cfg.lng("rtp.max-slope",3)));
    Lotus.msg(p,"&eFinding a safe spot &7· &f"
      +WorldMath.formatDistance(min)+"-"+WorldMath.formatDistance(radius)
      +" &7from centre in &f"+dim);
    for(int i=0;i<max;i++){
      p.sendSystemMessage(Txt.c("&eSearching &f"
        +WorldMath.progressBar((i+1)*100/max,10)
        +" &7"+(i+1)+"/"+max),true);
      int[] pt=WorldMath.rtpPointAttempt(random,cx,cz,min,radius,i);
      int x=pt[0],z=pt[1];
      if(Cfg.bool("rtp.avoid-claims",true)&&claimAt(dim,x,z)!=null)continue;
      if(Cfg.bool("rtp.avoid-lobby",true)&&inLobby(dim,x,z))continue;
      if(Cfg.bool("rtp.generate-chunks",true))
        lvl.getChunkAt(new BlockPos(x,64,z));
      else if(lvl.getChunkSource().getChunkNow(x>>4,z>>4)==null)continue;
      String biome=lvl.getBiome(new BlockPos(x,64,z)).unwrapKey()
        .map(k->k.identifier().getPath()).orElse("");
      if(biomeBad.contains(biome)
          ||!biomeOk.isEmpty()&&!biomeOk.contains(biome))continue;
      int y=lvl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z);
      BlockPos ground=new BlockPos(x,y-1,z),feet=new BlockPos(x,y,z);
      String gid=BuiltInRegistries.BLOCK.getKey(lvl.getBlockState(ground).getBlock())
        .getPath();
      if(WorldMath.unsafeRtpGround(gid)||groundBad.contains(gid))continue;
      if(!lvl.getFluidState(feet).isEmpty()||!lvl.getFluidState(ground).isEmpty())continue;
      if(!lvl.getBlockState(feet).isAir()&&!lvl.getBlockState(feet).canBeReplaced())continue;
      if(!lvl.getBlockState(feet.above()).isAir()
          &&!lvl.getBlockState(feet.above()).canBeReplaced())continue;
      int[] nb={lvl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x+2,z),
        lvl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x-2,z),
        lvl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z+2),
        lvl.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,x,z-2)};
      if(!WorldMath.rtpSlopeOk(y,nb,maxSlope))continue;
      boolean nearPlayer=false;
      if(avoidPlayers>0)for(ServerPlayer o:lvl.players()){
        if(o==p)continue;
        double ddx=o.getX()-(x+.5),ddz=o.getZ()-(z+.5);
        if(ddx*ddx+ddz*ddz<(double)avoidPlayers*avoidPlayers){
          nearPlayer=true;break;}}
      if(nearPlayer)continue;
      String dest=dim+"|"+(x+.5)+"|"+y+"|"+(z+.5)
        +"|"+p.getYRot()+"|0";
      double dx=x-p.getX(),dz=z-p.getZ();
      if(teleport(p,dest,true)){
        Lotus.msg(p,"&a&l✦ RTP &f"+x+", "+y+", "+z+" &7· &b"
          +WorldMath.prettyBiome(biome)+" &7· &f"
          +WorldMath.formatDistance(Math.hypot(dx,dz))+" "
          +WorldMath.direction8(dx,dz)
          +" &7· &e/lotus rtpback &7to return");return;}}
    // Failed search: short 10s retry, not the full cooldown (Paper parity).
    long fullMs=rtpCdMs(),retryMs=Math.min(10000L,fullMs);
    rtpAt.put(p.getUUID(),System.currentTimeMillis()-(fullMs-retryMs));
    Lotus.msg(p,"&c✖ No safe spot in &f"+max+" &ctries &7· retry in &f"
      +WorldMath.formatDuration(retryMs/1000));}
  // ---------- boss (LotusWorld; moved from LotusShop) ----------
  // Canonical boss home: /lotus boss GUI + summon + damage-split
  // reward live here. Numbers/rules identical to the shop-era
  // implementation and Paper defaults: pool 12000, HP 300,
  // cooldown 20h, 1%+ credited qualifies, top-fighter key, fade 30m.
  // Store keys world.boss.*; legacy shop.boss.* values are read
  // once as migration fallback and cleared on the next write.
  static Data data(ServerPlayer p){return Data.of(p.getUUID());}
  static String fmt(long v){return String.format(Locale.US,"%,d",v);}
  static String trimPct(double v){
    return v==Math.rint(v)?""+(long)v:""+v;}
  static void legend(Gui g,String... lines){
    g.set(49,It.make("book",1,"&e&lLegend",lines));}
  static void backToMenu(ServerPlayer p){if(Lotus.has("lotuscore"))
    CoreModule.openMenu(p);else p.closeContainer();}
  /** Cooldown end: new key, else legacy shop-era key (migration). */
  static long bossCooldownUntil(Data d){
    long v=d.getLong("world.boss.cooldownUntil",0);
    return v!=0?v:d.getLong("shop.boss.cooldownUntil",0);}
  static long bossLastMs(Data d){
    long v=d.getLong("world.boss.lastMs",0);
    return v!=0?v:d.getLong("shop.boss.lastMs",0);}
  static void bossStore(Data d,long lastMs,long cooldownUntil){
    d.setLong("world.boss.lastMs",lastMs);
    d.setLong("world.boss.cooldownUntil",cooldownUntil);
    d.setLong("shop.boss.lastMs",0); // migration: legacy cleared
    d.setLong("shop.boss.cooldownUntil",0);}
  /** Boss math, exact Paper ShopMath formulas (kept in World so
   *  the module no longer depends on shop math): credited damage
   *  capped at remaining health; 1% qualifier; key eligibility;
   *  largest-remainder split summing to the pool exactly. */
  static double creditedBossDamage(double finalDamage,double bossHealth){
    if(!(finalDamage>0)||!(bossHealth>0))return 0.0;
    return Math.min(finalDamage,bossHealth);}
  static boolean bossDamageQualifies(double damage,
      double totalCreditedDamage,double minPercent){
    if(!(damage>0))return false;
    if(!(minPercent>0))return true;
    if(!(totalCreditedDamage>0))return false;
    double pct=Math.min(100.0,minPercent);
    return damage*100.0>=totalCreditedDamage*pct-1e-9;}
  static boolean bossKeyEligible(long bossLastMs,long nowMs,
      long cooldownMs,boolean summoner){
    if(summoner)return true;
    if(bossLastMs<=0||cooldownMs<=0)return true;
    return nowMs-bossLastMs>=cooldownMs;}
  static long[] splitPoolByDamage(long pool,double[] damages){
    if(damages==null||damages.length==0||pool<0)return new long[0];
    double total=0.0;
    for(double d:damages)if(d>0)total+=d;
    long[] out=new long[damages.length];
    if(!(total>0)||pool==0)return out;
    double[] frac=new double[damages.length];
    long assigned=0L;
    for(int i=0;i<damages.length;i++){
      if(!(damages[i]>0))continue;
      double exact=pool*damages[i]/total;
      out[i]=(long)Math.floor(exact);
      frac[i]=exact-out[i];
      assigned+=out[i];}
    long leftover=pool-assigned;
    while(leftover>0){
      int best=-1;
      for(int i=0;i<damages.length;i++)
        if(damages[i]>0&&frac[i]>=0&&(best<0||frac[i]>frac[best]))best=i;
      if(best<0)break;
      out[best]++; frac[best]=-1.0; leftover--;}
    return out;}
  volatile UUID bossId; volatile UUID bossSummoner; volatile String bossKind;
  volatile double bossMaxHealth;
  /** Fighter names captured at credit time, so the damage table
   *  still names offline qualified fighters when paid. */
  final Map<UUID,String> bossNames=new java.util.concurrent.ConcurrentHashMap<>();
  /** Damage actually taken from each player: reward split source.
   *  Bystanders/AFK/alts with no damage get nothing; alts cannot
   *  multiply the fixed pool, they only split it. */
  final Map<UUID,Double> bossDamage=new java.util.concurrent.ConcurrentHashMap<>();
  static long bossPool(){return Cfg.scaleCoins(Math.max(0,
    Cfg.lngAny(12000,"boss.reward-pool","shop.boss-pool")));}
  static long bossCooldownMs(){
    long mins=Cfg.lng("boss.cooldown-minutes",-1);
    if(mins>=0)return mins*60_000L;
    return Math.max(0,
    Cfg.lngAny(20,"boss.cooldown-hours","shop.boss-cooldown-hours"))*3600_000L;}
  static double bossRadius(){return Math.max(0,Cfg.dbl("boss.radius",32));}
  static double bossRewardRadius(){
    return Math.max(0,Cfg.dbl("boss.reward-radius",0));}
  static String bossName(boolean warden){
    return warden?Cfg.get("boss.name","&d&lLotus Warden")
      :"&d&lLotus Wither";}
  static boolean bossWorldBlocked(ServerPlayer p){
    String dim=p.level().dimension().identifier().toString();
    String path=p.level().dimension().identifier().getPath();
    for(String w:Cfg.list("world-blacklists.boss",List.of()))
      if(w!=null&&(w.equalsIgnoreCase(dim)||w.equalsIgnoreCase(path)
        ||w.equalsIgnoreCase("world")&&path.equals("overworld")
        ||w.equalsIgnoreCase("world_nether")&&path.equals("the_nether")
        ||w.equalsIgnoreCase("world_the_end")&&path.equals("the_end")))
        return true;
    return false;}
  /** Qualifier: Paper boss.min-damage-percent, default 1% of
   *  max(boss max HP, credited player damage). */
  static double bossMinPercent(){
    return Math.max(0,Math.min(100,Cfg.dbl("boss.min-damage-percent",1.0)));}
  static boolean bossKeyEach(){return Cfg.bool("boss.crate-key-each",false);}
  static long bossLevelXp(){return Math.max(0,Cfg.lng("boss.level-xp",0));}
  /** HP: Paper boss.hp-base (legacy boss.hp) + hp-per-extra-player
   *  per extra player within boss.radius at summon. Default 300+0. */
  static long bossHp(ServerPlayer p){
    long base=Math.max(1,Cfg.lngAny(300,"boss.hp-base","boss.hp"));
    long per=Math.max(0,Cfg.lng("boss.hp-per-extra-player",0));
    if(per==0||Lotus.server==null)return base;
    double r=bossRadius();int nearby=0;
    for(ServerPlayer o:Lotus.server.getPlayerList().getPlayers())
      if(o.level()==p.level()&&o.distanceToSqr(p)<=r*r)nearby++;
    return base+per*Math.max(0,nearby-1);}
  /** LotusShop Coin Boost percent (Paper optional read: 0 when
   *  Shop absent/off), tiers 0/10/25/50/60/75 like Chance. */
  static int bossBoostPercent(Data d){
    if(!Lotus.has("lotusshop"))return 0;
    if(d.getLong("shop.perk.coin_boost.on",1)==0)return 0;
    int[] vals={0,10,25,50,60,75};
    int tier=(int)d.getLong("shop.perk.coin_boost.tier",0);
    return tier>=0&&tier<vals.length?vals[tier]:0;}
  static long bossBoosted(long share,int pct){
    int capped=Math.max(0,Math.min(75,pct));
    return share<=0||capped<=0?share
      :share+(long)Math.floor(share*capped/100.0);}
  /** Fade fixed at 30 minutes = 36000 ticks. */
  static final long BOSS_FADE_TICKS=30L*60L*20L;
  /** Canonical boss GUI (LotusWorld). */
  public void openBoss(ServerPlayer p){bossGui(p);}
  void bossGui(ServerPlayer p){
    if(!Perm.require(p,Perm.WORLD_BOSS))return;
    if(!Cfg.feat("boss")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    Data d=data(p); long cd=bossCooldownUntil(d)-System.currentTimeMillis();
    // Card wording: WorldMath.Lore, shared with Paper (identical).
    // Pool and Level XP are difficulty-scaled, as paid.
    Gui g=new Gui(6,Cfg.get("gui.titles.boss","&c&l\u2726 LOTUS BOSS \u2726"))
      .key("boss").label("Boss")
      .reopen(()->bossGui(p))
      .frame("wither_skeleton_skull","&c&l\u2726 LOTUS BOSS \u2726",
      io.github.ik4w4.lotus.world.WorldMath.Lore.bossHeader(bossPool(),true, // key counter always credited
        bossKeyEach(),bossCooldownMs()/60000L)).back("Menu",()->backToMenu(p));
    double perExtra=Math.max(0,Cfg.dbl("boss.hp-per-extra-player",0));
    long hpBase=Math.max(1,Cfg.lngAny(300,"boss.hp-base","boss.hp"));
    g.set(21,It.make("sculk_shrieker",1,io.github.ik4w4.lotus.world.WorldMath.Lore.bossSummonTitle(true),
      io.github.ik4w4.lotus.world.WorldMath.Lore.bossSummon(hpBase,perExtra)));
    g.set(23,It.make("wither_skeleton_skull",1,io.github.ik4w4.lotus.world.WorldMath.Lore.bossSummonTitle(false),
      io.github.ik4w4.lotus.world.WorldMath.Lore.bossSummon(hpBase,perExtra)));
    g.set(31,It.make("clock",1,io.github.ik4w4.lotus.world.WorldMath.Lore.bossClockTitle(bossId!=null),
      io.github.ik4w4.lotus.world.WorldMath.Lore.bossClock(bossId!=null,Math.max(0,cd),Lotus.isOp(p))));
    legend(g,io.github.ik4w4.lotus.world.WorldMath.Lore.bossLegend(bossMinPercent(),
      Cfg.scaleLevelXp(bossLevelXp())));
    g.onClick((pl,slot,shift,right)->{
      if(slot==21)summon(pl,true); if(slot==23)summon(pl,false);});
    g.open(p);}
  final Map<UUID,Long> bossClickAt=new ConcurrentHashMap<>();
  void summon(ServerPlayer p,boolean warden){
    if(!Perm.require(p,Perm.WORLD_BOSS))return;
    if(!Cfg.feat("boss")){Lotus.msg(p,Cfg.msg("feature-disabled"));return;}
    if(bossWorldBlocked(p)){
      Lotus.msg(p,"&c✖ Boss is blocked in this world");return;}
    long clickMs=Math.max(0,Cfg.lng("gui.click-cooldown-ms",300));
    long lastClick=bossClickAt.getOrDefault(p.getUUID(),0L);
    if(clickMs>0&&System.currentTimeMillis()-lastClick<clickMs)return;
    bossClickAt.put(p.getUUID(),System.currentTimeMillis());
    if(!Lotus.canModify(p,p.blockPosition())
        ||!Lotus.canModify(p,p.blockPosition().offset(3,1,0))){
      Lotus.msg(p,"&c✖ Summon outside claims/lobby (helpers need trust inside a claim)");return;}
    if(bossId!=null){Lotus.msg(p,"&c✖ A Lotus boss is already active");return;}
    long cd=bossCooldownUntil(data(p))-System.currentTimeMillis();
    if(cd>0&&!Lotus.isOp(p)){Lotus.msg(p,"&c✖ Boss cooldown: &f"+(cd/3600000)+"h "+(cd%3600000/60000)+"m");return;}
    BlockPos pos=p.blockPosition().offset(3,1,0);
    Entity e=spawnBossEntity(p,pos,warden);
    if(e==null){Lotus.msg(p,"&c✖ Summon failed here");return;}
    long hp=bossHp(p);
    if(e instanceof LivingEntity le){
      var attr=le.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH);
      if(attr!=null)attr.setBaseValue(hp); le.setHealth(hp);}
    e.setCustomName(Txt.c(bossName(warden)));
    e.setCustomNameVisible(true);
    bossId=e.getUUID(); bossSummoner=p.getUUID(); bossKind=warden?"warden":"wither";
    bossMaxHealth=hp;
    bossDamage.clear(); bossNames.clear();
    // Summoner cooldown starts at summon (Paper).
    long nowMs=System.currentTimeMillis();
    bossStore(data(p),nowMs,nowMs+bossCooldownMs());
    UUID id=bossId;
    Lotus.later(BOSS_FADE_TICKS,()->{if(id.equals(bossId)){bossId=null;bossKind=null;
      bossSummoner=null; bossDamage.clear(); bossNames.clear();
      if(!e.isRemoved())e.discard();
      bossMaxHealth=0;
      Lotus.broadcast("&7The Lotus boss faded away.");}});
    Lotus.broadcast("&d✦ &f"+p.getName().getString()+" &7summoned the &dLotus "
      +(warden?"Warden":"Wither")+"&7! &f"+fmt(hp)+" HP &7· pool &6"
      +fmt(bossPool())+" Coins &7by damage ("+trimPct(bossMinPercent())
      +"%+ qualifies, "+(bossKeyEach()?"key each":"top fighter key")+", fades 30m)");
    p.closeContainer();}
  /** GUI pick first, then boss.entity-preference fallback (Paper). */
  Entity spawnBossEntity(ServerPlayer p,BlockPos pos,boolean warden){
    List<String> wanted=new ArrayList<>();
    wanted.add(warden?"WARDEN":"WITHER");
    for(String s:Cfg.list("boss.entity-preference",
        List.of("WARDEN","WITHER","ELDER_GUARDIAN")))
      if(s!=null&&!wanted.contains(s.toUpperCase(Locale.ROOT)))
        wanted.add(s.toUpperCase(Locale.ROOT));
    for(String kind:wanted){
      Entity e=switch(kind){
        case "WARDEN"->EntityTypes.WARDEN.spawn(p.level(),pos,
          EntitySpawnReason.EVENT);
        case "WITHER"->EntityTypes.WITHER.spawn(p.level(),pos,
          EntitySpawnReason.EVENT);
        case "ELDER_GUARDIAN"->EntityTypes.ELDER_GUARDIAN.spawn(
          p.level(),pos,EntitySpawnReason.EVENT);
        default->null;};
      if(e!=null)return e;}
    return null;}
  // ---------- boss reward: tied to the summoned entity ----------
  public void onAfterDamage(LivingEntity victim,
      net.minecraft.world.damagesource.DamageSource source,
      float base,float taken,boolean blocked){
    if(bossId==null||!bossId.equals(victim.getUUID())||taken<=0)return;
    // Only credited player damage counts: creative/spectator
    // hits and non-player damage never enter the table, so
    // they cannot qualify, dilute, or inflate anyone's share.
    if(source.getEntity() instanceof ServerPlayer sp
        &&!sp.isCreative()&&!sp.isSpectator()){
      double credited=creditedBossDamage(taken,
        victim.getHealth()+taken);
      if(credited>0){
        bossDamage.merge(sp.getUUID(),credited,Double::sum);
        bossNames.put(sp.getUUID(),sp.getScoreboardName());}}}
  public void onEntityDeath(LivingEntity victim,
      net.minecraft.world.damagesource.DamageSource source){
    if(bossId==null||!bossId.equals(victim.getUUID()))return;
    UUID summoner=bossSummoner;
    double maxHp=bossMaxHealth;
    double rewardR=bossRewardRadius();
    ServerLevel bossLevel=victim.level() instanceof ServerLevel sl?sl:null;
    double bossX=victim.getX(),bossY=victim.getY(),bossZ=victim.getZ();
    Map<UUID,Double> dmg=new HashMap<>(bossDamage);
    Map<UUID,String> names=new HashMap<>(bossNames);
    bossId=null; bossKind=null; bossSummoner=null; bossDamage.clear();
    bossNames.clear(); bossMaxHealth=0;
    double total=dmg.values().stream().mapToDouble(Double::doubleValue).sum();
    // Paper rule: qualified = >= min% of max(boss max HP, total
    // credited player damage), so environmental damage/healing
    // cannot mint qualifiers. Bystanders/AFK/alts under it get 0.
    // Presence is NOT required (reward-radius 0): offline
    // qualified fighters are paid Coins via Data.
    List<Map.Entry<UUID,Double>> ranked=new ArrayList<>(dmg.entrySet());
    ranked.sort((a,b)->{int c=Double.compare(b.getValue(),a.getValue());
      return c!=0?c:a.getKey().compareTo(b.getKey());});
    List<Map.Entry<UUID,Double>> fighters=new ArrayList<>();
    for(Map.Entry<UUID,Double> e:ranked){
      if(!bossDamageQualifies(e.getValue(),
          Math.max(maxHp,total),bossMinPercent()))continue;
      if(rewardR>0){
        ServerPlayer fp=Lotus.server==null?null
          :Lotus.server.getPlayerList().getPlayer(e.getKey());
        if(fp==null||fp.level()!=bossLevel)continue;
        double dx=fp.getX()-bossX,dy=fp.getY()-bossY,dz=fp.getZ()-bossZ;
        if(dx*dx+dy*dy+dz*dz>rewardR*rewardR)continue;}
      fighters.add(e);}
    long pool=bossPool();
    // Damage-proportional, exact pool, remainder to top fighter
    // (index 0); shares sum to the pool exactly before each
    // fighter's Coin Boost (Paper) and purse-cap clamp.
    double[] fighterDmg=fighters.stream()
      .mapToDouble(Map.Entry::getValue).toArray();
    long[] shares=splitPoolByDamage(pool,fighterDmg);
    Map<UUID,Long> payBy=new HashMap<>();
    for(int i=0;i<fighters.size();i++)payBy.put(fighters.get(i).getKey(),shares[i]);
    long nowMs=System.currentTimeMillis(),cdMs=bossCooldownMs();
    UUID topId=fighters.isEmpty()?null:fighters.get(0).getKey();
    Set<UUID> keyBy=new HashSet<>();
    Map<UUID,Long> appliedBy=new HashMap<>();
    for(int i=0;i<fighters.size();i++){
      UUID id=fighters.get(i).getKey();
      ServerPlayer online=Lotus.server==null?null
        :Lotus.server.getPlayerList().getPlayer(id);
      Data d=Data.of(id);
      long pay=bossBoosted(shares[i],bossBoostPercent(d));
      long applied=online!=null
        ?Lotus.coins(online,pay,"boss reward")
        :d.giveApplied(pay); // offline qualified: paid
      appliedBy.put(id,applied);
      // Crate key: top fighter only by default, each qualified
      // fighter with boss.crate-key-each; once per cooldown
      // (summoner eligible: their cooldown started at summon).
      // Eligibility read BEFORE the reward cooldown is stored.
      // Virtual counter = pending queue: credited offline and
      // even while LotusChance is absent (Paper pending-key
      // parity), claimed once from the crate GUI, no expiry.
      boolean key=(bossKeyEach()||i==0)
        &&bossKeyEligible(bossLastMs(d),
          nowMs,cdMs,id.equals(summoner));
      if(key){d.addLong("chance.keys.common",1,0,Long.MAX_VALUE);
        keyBy.add(id);}
      // Paper: taking a reward sets this fighter's cooldown
      // whoever summoned (alt rotation cannot farm), but an
      // already-running cooldown is never extended.
      if(bossCooldownUntil(d)<=nowMs)
        bossStore(d,nowMs,nowMs+cdMs);
      long lvlXp=bossLevelXp();
      if(lvlXp>0){
        if(online!=null&&Lotus.has("lotuscore"))
          // addLevelXp scales internally; pass base (offline path
          // below scales once itself). Pre-scaling double-paid.
          CoreModule.addLevelXp(online,lvlXp);
        else d.addLong("level.xp",Cfg.scaleLevelXp(lvlXp),0,Long.MAX_VALUE);}
      if(online!=null)Lotus.msg(online,Cfg.msg(
        key?"boss-reward":"boss-reward-no-key","coins",fmt(applied)));}
    for(Map.Entry<UUID,Double> e:ranked)
      if(!payBy.containsKey(e.getKey())){
        ServerPlayer online=Lotus.server==null?null
          :Lotus.server.getPlayerList().getPlayer(e.getKey());
        if(online!=null)Lotus.msg(online,Cfg.msg("boss-not-qualified",
          "percent",trimPct(bossMinPercent())));}
    // Damage table broadcast: every credited fighter ranked,
    // share of credited player damage, Coins paid (0 under 1%).
    Lotus.broadcast("&d✦ &lLotus boss down &7· pool &6"+fmt(pool)
      +" Coins &7by damage · "+trimPct(bossMinPercent())
      +"%+ qualifies · "+(bossKeyEach()?"key each":"top fighter key"));
    if(ranked.isEmpty())
      Lotus.broadcast("&7No credited player damage: pool unpaid.");
    for(int i=0;i<ranked.size();i++){
      Map.Entry<UUID,Double> e=ranked.get(i);
      String name=names.getOrDefault(e.getKey(),
        Data.of(e.getKey()).get("name",e.getKey().toString().substring(0,8)));
      boolean qualified=payBy.containsKey(e.getKey());
      Lotus.broadcast("&7#"+(i+1)+" &f"+name+" &7· &f"
        +String.format(Locale.ROOT,"%.1f",e.getValue())+" dmg &7(&f"
        +String.format(Locale.ROOT,"%.1f",
          total>0?100*e.getValue()/total:0)+"%&7) · &6+"
        +fmt(appliedBy.getOrDefault(e.getKey(),0L))+" Coins"
        +(qualified?"":" &7(under "+trimPct(bossMinPercent())+"%: 0)")
        +(keyBy.contains(e.getKey())?" &7+ &dCommon Crate Key":""));}
    if(!ranked.isEmpty()&&fighters.isEmpty())
      Lotus.broadcast("&7No qualified fighters ("
        +trimPct(bossMinPercent())+"%+ credited damage needed): pool unpaid.");
  }

  /** Admin: clear one player's boss cooldown (new + legacy keys). */
  int bossReset(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c){
    if(!Perm.require(c.getSource(),Perm.WORLD_ADMIN))return 0;
    ServerPlayer t=Cmd.requirePlayer(c.getSource(),
      StringArgumentType.getString(c,"player"));
    if(t==null)return 0;
    bossStore(data(t),0,0);
    c.getSource().sendSystemMessage(Txt.c(
      "&a\u2714 Reset &fboss &7for &f"+t.getScoreboardName()));
    return 1;}
  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack>
      bossAdminNode(){
    return lit("boss").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->Cmd.usage(c.getSource(),
        "&c&l\u2726 Boss admin",
        "&e/lotus world boss reset &7<player>",
        "&e/lotus admin boss reset &7<player>"))
      .then(lit("reset").then(Cmd.player()
        .executes(this::bossReset)));}
  // ================= lobby wizard / NPCs / hologram / generation ====
  // Template geometry + protection keys are the Paper LobbyTemplate
  // table itself (compile-included neutral source).
  static final Map<String,Map<String,String>> PALETTES=Map.of(
    "lotus",Map.of("surface","grass_block","subsurface","dirt","core","stone",
      "trim","purple_concrete","accent","glowstone","path","gravel"),
    "classic",Map.of("surface","grass_block","subsurface","dirt","core","cobblestone",
      "trim","oak_planks","accent","glowstone","path","gravel"),
    "desert",Map.of("surface","sand","subsurface","sandstone","core","cut_sandstone",
      "trim","red_sandstone","accent","sea_lantern","path","smooth_sandstone"),
    "nether",Map.of("surface","crimson_nylium","subsurface","netherrack","core","basalt",
      "trim","nether_bricks","accent","glowstone","path","soul_soil"),
    "end",Map.of("surface","end_stone","subsurface","end_stone","core","end_stone_bricks",
      "trim","purpur_block","accent","sea_lantern","path","obsidian"));
  static final String[] GUI_MATERIALS={"grass_block","dirt","stone","cobblestone",
    "stone_bricks","oak_planks","quartz_block","purple_concrete","white_concrete",
    "black_concrete","glowstone","sea_lantern","sandstone","nether_bricks",
    "end_stone","end_stone_bricks","purpur_block","obsidian","gravel","glass",
    "prismarine"};
  // type, display, helmet, dispatch command ("" = survival special)
  static final String[][] NPCS={
    {"shop","&6&lSHOP","golden_helmet","lotus shop"},
    {"quests","&b&lQUESTS","chainmail_helmet","lotus quests"},
    {"level","&d&lLEVEL","diamond_helmet","lotus level"},
    {"daily","&e&lDAILY","iron_helmet","lotus daily"},
    {"survival","&a&lSURVIVAL","netherite_helmet",""},
    {"menu","&f&lMENU","","lotus menu"}};
  static String lobbyTemplate(){String t=io.github.ik4w4.lotus.world
    .LobbyTemplate.normalize(Cfg.get("lobby.template.type","void-island"));
    return t==null?"void-island":t;}
  static int lobbySize(){return io.github.ik4w4.lotus.world.LobbyTemplate.clamp(
    (int)Cfg.lng("lobby.template.size",16),
    (int)Cfg.lng("lobby.template.min-size",4),
    (int)Cfg.lng("lobby.template.max-size",48));}
  static int lobbyDepth(){return io.github.ik4w4.lotus.world.LobbyTemplate.clamp(
    (int)Cfg.lng("lobby.template.depth",6),1,
    (int)Cfg.lng("lobby.template.max-depth",32));}
  static String lobbyPalette(){String p=io.github.ik4w4.lotus.world
    .LobbyTemplate.normalizePalette(Cfg.get("lobby.template.palette","lotus"));
    return p==null?"lotus":p;}
  static String roleMaterial(String role){
    if(lobbyPalette().equals("custom")){
      String m=Cfg.get("lobby.template.materials."+role,null);
      if(m!=null&&!m.isBlank())return m.toLowerCase(Locale.ROOT);}
    return PALETTES.getOrDefault(lobbyPalette(),PALETTES.get("lotus"))
      .getOrDefault(role,"stone");}
  static boolean protection(String key){
    if(key.equals("damage"))
      return io.github.ik4w4.lotus.world.LobbyTemplate.DAMAGE_GROUP.stream()
        .allMatch(k->Cfg.bool("lobby.protection."+k,false));
    boolean def=switch(key){case "hunger","fall-damage","environment-damage",
      "item-drop","item-pickup"->false;default->true;};
    return Cfg.bool("lobby.protection."+key,def);}
  static boolean lobbyBypass(ServerPlayer p){
    return Perm.has(p,Perm.CLAIM_BYPASS)
      ||(Cfg.bool("lobby.op-bypass",false)&&Lotus.isOp(p));}
  BlockPos lobbyBlock(){
    String[] l=parseLoc(lobbyLoc());if(l==null)return null;
    return new BlockPos((int)Math.floor(Double.parseDouble(l[1])),
      (int)Math.floor(Double.parseDouble(l[2])),
      (int)Math.floor(Double.parseDouble(l[3])));}
  ServerLevel lobbyLevel(){
    String[] l=parseLoc(lobbyLoc());
    if(l==null||Lotus.server==null)return null;
    return Lotus.server.getLevel(ResourceKey.create(
      net.minecraft.core.registries.Registries.DIMENSION,Identifier.parse(l[0])));}
  void setLobbyHere(ServerPlayer p){
    serverKv().set("world.lobby",loc(p));
    Cfg.set("lobby.spawn",loc(p));
    Lotus.msg(p,Cfg.msg("lobby-spawn-set"));}
  // ---- NPC armor stands ----
  final Map<UUID,Long> npcClickAt=new ConcurrentHashMap<>();
  public boolean onEntityUse(ServerPlayer p,net.minecraft.world.entity.Entity e){
    if(!Cfg.feat("npc"))return false;
    for(String[] npc:NPCS){
      if(!e.entityTags().contains("lotus_npc_"+npc[0]))continue;
      long now=System.currentTimeMillis();
      long clickCd=Math.max(0,Cfg.lng("npc.click-cooldown-ms",500));
      if(now-npcClickAt.getOrDefault(p.getUUID(),0L)<clickCd)return true;
      npcClickAt.put(p.getUUID(),now);
      if(npc[0].equals("survival")){
        String dest=serverKv().get("world.spawn",null);
        if(Cfg.bool("npc.survival-teleport",false)&&dest!=null
            &&teleport(p,dest,true))Lotus.msg(p,"&a&l✦ Survival");
        else rtp(p);
      }else dispatch(p,Cfg.get("npc.commands."+npc[0],npc[3]));
      return true;}
    return false;}
  static void dispatch(ServerPlayer p,String command){
    if(Lotus.server==null)return;
    Lotus.server.getCommands().performPrefixedCommand(
      p.createCommandSourceStack(),command);}
  void clearTagged(ServerLevel lvl,String tag){
    if(lvl==null)return;
    List<net.minecraft.world.entity.Entity> kill=new ArrayList<>();
    for(net.minecraft.world.entity.Entity e:lvl.getAllEntities())
      if(e.entityTags().contains(tag))kill.add(e);
    kill.forEach(net.minecraft.world.entity.Entity::discard);}
  net.minecraft.world.entity.decoration.ArmorStand stand(ServerLevel lvl,
      double x,double y,double z,float yaw,String name,String helmet,String tag){
    var e=net.minecraft.world.entity.EntityTypes.ARMOR_STAND.spawn(lvl,
      new BlockPos((int)Math.floor(x),(int)Math.floor(y),(int)Math.floor(z)),
      net.minecraft.world.entity.EntitySpawnReason.EVENT);
    if(e==null)return null;
    e.setPos(x,y,z);e.setYRot(yaw);e.setYHeadRot(yaw);
    e.setInvisible(helmet==null||helmet.isEmpty());
    e.setNoGravity(true);e.setPermanentlyInvulnerable(true);
    e.setCustomName(Txt.c(name));e.setCustomNameVisible(true);
    if(helmet!=null&&!helmet.isEmpty())
      e.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD,
        It.make(helmet,1,null));
    e.addTag(tag);
    return e;}
  void placeNpcRing(ServerPlayer actor){
    String[] l=parseLoc(lobbyLoc());ServerLevel lvl=lobbyLevel();
    if(l==null||lvl==null){if(actor!=null)Lotus.msg(actor,"&c✖ No lobby set.");return;}
    double cx=Double.parseDouble(l[1]),cy=Double.parseDouble(l[2]),
      cz=Double.parseDouble(l[3]);
    double radius=Cfg.dbl("lobby.npc-ring-radius",6.0);
    for(int i=0;i<NPCS.length;i++){
      double[] slot=io.github.ik4w4.lotus.world.LobbyTemplate
        .ringSlot(i,NPCS.length,radius);
      String locStr=l[0]+"|"+(cx+slot[0])+"|"+cy+"|"+(cz+slot[1])
        +"|"+slot[2]+"|0";
      serverKv().set("world.npc."+NPCS[i][0],locStr);}
    respawnNpcs();
    if(actor!=null)Lotus.msg(actor,"&a✔ NPC ring placed &7(radius &f"
      +radius+"&7, "+NPCS.length+" NPCs)");}
  void respawnNpcs(){
    ServerLevel lvl=lobbyLevel();if(lvl==null)return;
    for(String[] npc:NPCS)clearTagged(lvl,"lotus_npc_"+npc[0]);
    if(!Cfg.feat("npc"))return;
    for(String[] npc:NPCS){
      String[] a=parseLoc(serverKv().get("world.npc."+npc[0],null));
      if(a==null||a.length<6)continue;
      String helmet=Cfg.get("npc.helmets."+npc[0],npc[2]);
      stand(lvl,Double.parseDouble(a[1]),Double.parseDouble(a[2]),
        Double.parseDouble(a[3]),Float.parseFloat(a[4]),
        Cfg.get("npc.names."+npc[0],npc[1]),
        helmet==null?"":helmet.toLowerCase(Locale.ROOT),
        "lotus_npc_"+npc[0]);}}
  // ---- hologram ----
  List<String> hologramLines(){
    String raw=serverKv().get("world.lobby.hologram.lines",null);
    if(raw==null||raw.isBlank())return List.of("&d&l✦ LOTUS ✦",
      "&fRight-click &a&lSURVIVAL &fto play","&e/lotus menu");
    return Arrays.asList(raw.split("\\\\n",-1));}
  void respawnHologram(){
    ServerLevel lvl=lobbyLevel();if(lvl==null)return;
    clearTagged(lvl,"lotus_holo");
    if(!Cfg.bool("lobby.hologram.enabled",true))return;
    String[] l=parseLoc(lobbyLoc());if(l==null)return;
    double x=Double.parseDouble(l[1]),y=Double.parseDouble(l[2]),
      z=Double.parseDouble(l[3]);
    double offset=Cfg.dbl("lobby.hologram.offset-y",3.4);
    double spacing=Cfg.dbl("lobby.hologram.line-spacing",0.28);
    int max=(int)Math.max(1,Cfg.lng("lobby.hologram.max-lines",8));
    List<String> lines=hologramLines();
    for(int i=0;i<Math.min(lines.size(),max);i++){
      double ly=io.github.ik4w4.lotus.world.LobbyTemplate
        .hologramLineY(y+offset,i,spacing);
      stand(lvl,x,ly,z,0,lines.get(i),"","lotus_holo");}}
  void ensureLobbyEntities(){
    respawnNpcs();respawnHologram();}
  // ---- generation / backup / undo / schematics ----
  java.nio.file.Path lobbyFile(String name){
    return Cfg.dir().resolve(name);}
  // Canonical schematic shape = Paper JSON v1 (LobbySchematic,
  // compile-shared): origin-aligned, blockstate data, strict
  // parse. Legacy mod .txt files still read (fromAny); every
  // new write is .json. Backup includeAir=true so undo restores
  // air exactly; export includeAir=false.
  static String blockDataString(
      net.minecraft.world.level.block.state.BlockState state){
    String id=BuiltInRegistries.BLOCK.getKey(state.getBlock())
      .toString();
    StringBuilder out=new StringBuilder(id);
    boolean first=true;
    for(var prop:state.getProperties()){
      out.append(first?'[':',').append(prop.getName()).append('=')
        .append(state.getValue(prop));
      first=false;}
    if(!first)out.append(']');
    return out.toString();}
  @SuppressWarnings({"unchecked","rawtypes"})
  static void setBlockData(ServerLevel lvl,BlockPos pos,
      String material,String data){
    String id=data!=null&&!data.isEmpty()?data
      :"minecraft:"+material.toLowerCase(Locale.ROOT);
    String props=null;
    int bracket=id.indexOf('[');
    if(bracket>=0){props=id.substring(bracket+1,id.length()-1);
      id=id.substring(0,bracket);}
    var block=BuiltInRegistries.BLOCK.getValue(Identifier.parse(id));
    if(block==null)return;
    var state=block.defaultBlockState();
    if(props!=null&&!props.isEmpty())
      for(String pair:props.split(",")){
        int eq=pair.indexOf('=');
        if(eq<0)continue;
        String key=pair.substring(0,eq),val=pair.substring(eq+1);
        for(var prop:state.getProperties())
          if(prop.getName().equals(key)){
            var parsed=prop.getValue(val);
            if(parsed.isPresent())
              state=state.setValue((net.minecraft.world.level.block
                .state.properties.Property)prop,
                (Comparable)parsed.get());
            break;}}
    lvl.setBlock(pos,state,3);}
  io.github.ik4w4.lotus.world.LobbySchematic.Schematic
      captureLobby(String name,boolean includeAir){
    ServerLevel lvl=lobbyLevel();BlockPos c=lobbyBlock();
    if(lvl==null||c==null)return null;
    int[] b=io.github.ik4w4.lotus.world.LobbyTemplate
      .bounds(lobbyTemplate(),lobbySize(),lobbyDepth());
    if(io.github.ik4w4.lotus.world.LobbyTemplate.volume(b)>400_000)
      return null;
    var s=new io.github.ik4w4.lotus.world.LobbySchematic.Schematic();
    s.name=name;
    s.world=lvl.dimension().identifier().toString();
    s.sizeX=b[3]-b[0]+1;s.sizeY=b[4]-b[1]+1;s.sizeZ=b[5]-b[2]+1;
    s.originX=-b[0];s.originY=-b[1];s.originZ=-b[2];
    s.minX=c.getX()+b[0];s.minY=c.getY()+b[1];s.minZ=c.getZ()+b[2];
    s.hasMin=true;s.includeAir=includeAir;
    for(int dx=b[0];dx<=b[3];dx++)for(int dy=b[1];dy<=b[4];dy++)
      for(int dz=b[2];dz<=b[5];dz++){
        var state=lvl.getBlockState(c.offset(dx,dy,dz));
        String path=BuiltInRegistries.BLOCK.getKey(state.getBlock())
          .getPath();
        boolean air=path.equals("air")||path.equals("cave_air")
          ||path.equals("void_air");
        if(air&&!includeAir)continue;
        s.blocks.add(new io.github.ik4w4.lotus.world
          .LobbySchematic.BlockEntry(dx-b[0],dy-b[1],dz-b[2],
            path.toUpperCase(Locale.ROOT),blockDataString(state)));}
    return s;}
  boolean snapshotLobby(String file){
    var s=captureLobby(file,true);
    if(s==null)return false;
    try{java.nio.file.Files.createDirectories(Cfg.dir());
      java.nio.file.Files.writeString(lobbyFile(file),
        io.github.ik4w4.lotus.world.LobbySchematic.toJson(s));
      return true;}catch(Exception e){return false;}}
  /** Restore a backup/schematic file (JSON v1 or legacy .txt),
   *  origin aligned to the lobby spawn. Returns blocks placed,
   *  or -1 when the file is missing/malformed (nothing placed:
   *  parse is strict and whole-file). */
  int restoreLobbyFile(java.nio.file.Path file){
    ServerLevel lvl=lobbyLevel();BlockPos c=lobbyBlock();
    if(lvl==null||c==null||!java.nio.file.Files.exists(file))
      return -1;
    try{
      var s=io.github.ik4w4.lotus.world.LobbySchematic.fromAny(
        java.nio.file.Files.readString(file),400_000);
      List<io.github.ik4w4.lotus.world.LobbySchematic.BlockEntry>
        entries=new ArrayList<>(s.blocks);
      entries.sort(java.util.Comparator.comparingInt(e->e.y));
      for(var e:entries)
        setBlockData(lvl,c.offset(e.x-s.originX,e.y-s.originY,
          e.z-s.originZ),e.material,e.data);
      return entries.size();
    }catch(Exception e){return -1;}}
  boolean restoreLobby(String file){
    int n=restoreLobbyFile(lobbyFile(file));
    if(n>=0)return true;
    // Legacy backup name from before the JSON unify.
    if(file.endsWith(".json"))
      return restoreLobbyFile(lobbyFile(
        file.substring(0,file.length()-5)+".txt"))>=0;
    return false;}
  static void setBlock(ServerLevel lvl,BlockPos pos,String mat){
    var block=BuiltInRegistries.BLOCK.getValue(
      Identifier.parse(mat.contains(":")?mat:"minecraft:"+mat));
    if(block!=null)lvl.setBlock(pos,block.defaultBlockState(),3);}
  int generateLobby(ServerPlayer actor){
    ServerLevel lvl=lobbyLevel();BlockPos c=lobbyBlock();
    if(lvl==null||c==null){
      if(actor!=null)Lotus.msg(actor,"&c✖ Set the lobby first: &e/lotus lobby set");
      return -1;}
    var blocks=io.github.ik4w4.lotus.world.LobbyTemplate
      .blocks(lobbyTemplate(),lobbySize(),lobbyDepth());
    long max=Cfg.lng("lobby.template.max-blocks",120000);
    if(blocks.size()>max){
      if(actor!=null)Lotus.msg(actor,"&c✖ Template is &f"+blocks.size()
        +" &cblocks, max &f"+max+"&c. Lower size/depth.");
      return -1;}
    if(!snapshotLobby("lobby-backup.json")){
      if(actor!=null)Lotus.msg(actor,"&c✖ Backup failed (region too big?). Nothing changed.");
      return -1;}
    if(lobbyTemplate().equals("none")){
      // Clear the template volume to air.
      int[] b=io.github.ik4w4.lotus.world.LobbyTemplate
        .bounds("flat",lobbySize(),lobbyDepth());
      for(int dx=b[0];dx<=b[3];dx++)for(int dy=b[1];dy<=b[4];dy++)
        for(int dz=b[2];dz<=b[5];dz++)
          setBlock(lvl,c.offset(dx,dy,dz),"air");
    }else for(var blk:blocks)
      setBlock(lvl,c.offset(blk.dx,blk.dy,blk.dz),roleMaterial(blk.role));
    ensureLobbyEntities();
    if(actor!=null)Lotus.msg(actor,Cfg.msg("lobby-generated",
      "template",lobbyTemplate(),"blocks",Integer.toString(blocks.size())));
    return blocks.size();}
  boolean undoLobby(ServerPlayer actor){
    boolean has=java.nio.file.Files.exists(lobbyFile("lobby-backup.json"))
      ||java.nio.file.Files.exists(lobbyFile("lobby-backup.txt"));
    if(!has){
      if(actor!=null)Lotus.msg(actor,Cfg.msg("lobby-no-backup"));return false;}
    // Swap current <-> backup so undo again redoes.
    boolean snapped=snapshotLobby("lobby-undo-swap.json");
    boolean ok=restoreLobby("lobby-backup.json");
    if(ok&&snapped)try{
      java.nio.file.Files.move(lobbyFile("lobby-undo-swap.json"),
        lobbyFile("lobby-backup.json"),
        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }catch(Exception ignored){}
    if(ok){ensureLobbyEntities();
      if(actor!=null)Lotus.msg(actor,Cfg.msg("lobby-undone"));}
    return ok;}
  boolean exportLobby(ServerPlayer actor,String name){
    if(!io.github.ik4w4.lotus.world.LobbyTemplate.validFileName(name)){
      Lotus.msg(actor,"&c✖ Name: &fa-z, 0-9, _ or -");return false;}
    if(lobbyLevel()==null||lobbyBlock()==null){
      Lotus.msg(actor,"&c✖ No lobby set.");return false;}
    java.nio.file.Path file=lobbyFile("schematics")
      .resolve(name+".json");
    if(java.nio.file.Files.exists(file)){
      Lotus.msg(actor,"&c✖ schematics/"+name
        +".json already exists");return false;}
    var s=captureLobby(name,false);
    if(s==null){Lotus.msg(actor,"&c✖ Export failed.");return false;}
    try{java.nio.file.Files.createDirectories(lobbyFile("schematics"));
      java.nio.file.Files.writeString(file,
        io.github.ik4w4.lotus.world.LobbySchematic.toJson(s));
      Lotus.msg(actor,"&a✔ Exported &f"+name+" &7("
        +s.blocks.size()+" blocks)");
      return true;}catch(Exception e){
      Lotus.msg(actor,"&c✖ Export failed.");return false;}}
  boolean importLobby(ServerPlayer actor,String name){
    if(!io.github.ik4w4.lotus.world.LobbyTemplate.validFileName(name)){
      Lotus.msg(actor,"&c✖ Name: &fa-z, 0-9, _ or -");return false;}
    if(lobbyLevel()==null||lobbyBlock()==null){
      Lotus.msg(actor,"&c✖ No lobby set.");return false;}
    java.nio.file.Path file=lobbyFile("schematics")
      .resolve(name+".json");
    if(!java.nio.file.Files.exists(file))
      file=lobbyFile("schematics").resolve(name+".txt"); // legacy
    if(!java.nio.file.Files.exists(file)){
      Lotus.msg(actor,"&c✖ No schematic &f"+name);return false;}
    if(!snapshotLobby("lobby-backup.json")){
      Lotus.msg(actor,"&c✖ Backup failed. Nothing changed.");return false;}
    int n=restoreLobbyFile(file);
    if(n<0){
      Lotus.msg(actor,"&c✖ Schematic &f"+name
        +" &cis malformed. Nothing placed.");return false;}
    ensureLobbyEntities();
    Lotus.msg(actor,"&a✔ Imported &f"+name+" &7("+n
      +" blocks) · &e/lotus lobby undo");
    return true;}
  // ---- wizard GUI ----
  // Card wording comes from WorldMath.Lore, shared with Paper, so
  // both platforms read identically. Click steps match Paper too
  // (left -1, right +1; hologram height 0.1/shift 0.5, spacing
  // 0.02/shift 0.1), so the shared click lines stay true here.
  Gui lobbyGui(ServerPlayer p,String title,String header,
      String backLabel,Consumer<ServerPlayer> back,String... headerLore){
    Gui g=new Gui(6,title).key("lobby-"+header).label("Lobby Setup")
      .frame("nether_star",header,headerLore)
      .back(backLabel,()->back.accept(p));
    g.set(49,It.make("book",1,"&e&lLegend",io.github.ik4w4.lotus.world.WorldMath.Lore.lobbyLegend()));
    return g;}
  static String templateIcon(String template){
    if(template.equals("flat"))return "grass_block";
    if(template.equals("platform"))return "stone_bricks";
    if(template.equals("none"))return "barrier";
    return "end_stone";}
  public void openLobbySetup(ServerPlayer p){
    if(!Perm.require(p,Perm.WORLD_ADMIN))return;
    Gui g=lobbyGui(p,"&d&l\u2726 Lobby Setup","&d&lLobby Setup","Admin Hub",
      pl->{if(Lotus.has("lotuscore"))
        io.github.ik4w4.lotus.modules.core.CoreModule.openAdminHub(pl);
        else pl.closeContainer();},
      io.github.ik4w4.lotus.world.WorldMath.Lore.lobbyHeaderMain(lobbyLoc()!=null));
    g.reopen(()->openLobbySetup(p));
    long blocks=io.github.ik4w4.lotus.world.LobbyTemplate
      .count(lobbyTemplate(),lobbySize(),lobbyDepth());
    g.set(10,It.make(templateIcon(lobbyTemplate()),1,
      io.github.ik4w4.lotus.world.WorldMath.Lore.titleTemplate(io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(lobbyTemplate())),
      io.github.ik4w4.lotus.world.WorldMath.Lore.templateCard()));
    g.set(11,It.make("compass",Math.max(1,Math.min(64,lobbySize())),
      io.github.ik4w4.lotus.world.WorldMath.Lore.titleSize(lobbySize()),io.github.ik4w4.lotus.world.WorldMath.Lore.sizeCard(blocks)));
    g.set(12,It.make("ladder",1,io.github.ik4w4.lotus.world.WorldMath.Lore.titleDepth(lobbyDepth()),
      io.github.ik4w4.lotus.world.WorldMath.Lore.depthCard()));
    g.set(13,It.make("painting",1,
      io.github.ik4w4.lotus.world.WorldMath.Lore.titlePalette(io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(lobbyPalette())),
      io.github.ik4w4.lotus.world.WorldMath.Lore.paletteCard(io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(roleMaterial("surface")),
        io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(roleMaterial("trim")))));
    g.set(14,It.make("bricks",1,"&e&lMaterials",io.github.ik4w4.lotus.world.WorldMath.Lore.materialsCard()));
    g.set(15,It.make("shield",1,"&e&lProtection",
      io.github.ik4w4.lotus.world.WorldMath.Lore.protectionCard(lobbyRadius())));
    g.set(16,It.make("ender_pearl",1,"&e&lPositions",
      io.github.ik4w4.lotus.world.WorldMath.Lore.positionsCard()));
    boolean join=Cfg.bool("lobby.join-to-lobby",true);
    g.set(19,It.make(join?"lime_dye":"gray_dye",1,"&e&lJoin at lobby",
      io.github.ik4w4.lotus.world.WorldMath.Lore.joinSpawnCard(join)));
    g.set(20,It.make("name_tag",1,
      io.github.ik4w4.lotus.world.WorldMath.Lore.titleHologram(Cfg.bool("lobby.hologram.enabled",true)),
      io.github.ik4w4.lotus.world.WorldMath.Lore.hologramCard(hologramLines().size())));
    boolean particles=Cfg.bool("lobby.particles.enabled",true);
    g.set(21,It.make(particles?"lime_dye":"gray_dye",1,"&e&lParticles",
      io.github.ik4w4.lotus.world.WorldMath.Lore.particlesCard(particles,"End Rod")));
    g.set(22,It.make("tnt",1,"&a&lGenerate here",
      io.github.ik4w4.lotus.world.WorldMath.Lore.generateCard(io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(lobbyTemplate()),blocks)));
    g.set(23,It.make("chest",1,"&e&lBack up region",io.github.ik4w4.lotus.world.WorldMath.Lore.backupCard()));
    boolean hasBackup=java.nio.file.Files.exists(lobbyFile("lobby-backup.json"))
      ||java.nio.file.Files.exists(lobbyFile("lobby-backup.txt"));
    g.set(24,It.make("clock",1,"&e&lUndo",io.github.ik4w4.lotus.world.WorldMath.Lore.undoCard(hasBackup)));
    // Export/import stay command-only on the mod (Paper exports on
    // click), so this card keeps its own truthful wording.
    g.set(25,It.make("filled_map",1,"&e&lExport / Import",
      "&7Use a command for both:",
      "&f/lotus lobby export <name>",
      "&f/lotus lobby import <name>"));
    g.set(31,It.make("oak_door",1,"&e&lGo to Lobby",io.github.ik4w4.lotus.world.WorldMath.Lore.goToLobbyCard()));
    g.onClick((pl,slot,shift,right)->{
      switch(slot){
        case 10->{Cfg.set("lobby.template.type",
          io.github.ik4w4.lotus.world.LobbyTemplate.cycle(
            io.github.ik4w4.lotus.world.LobbyTemplate.TEMPLATES,
            lobbyTemplate(),right?-1:1));openLobbySetup(pl);}
        case 11->{int step=(shift?5:1)*(right?1:-1);
          Cfg.set("lobby.template.size",Integer.toString(
            io.github.ik4w4.lotus.world.LobbyTemplate.clamp(lobbySize()+step,
              (int)Cfg.lng("lobby.template.min-size",4),
              (int)Cfg.lng("lobby.template.max-size",48))));
          openLobbySetup(pl);}
        case 12->{int step=(shift?5:1)*(right?1:-1);
          Cfg.set("lobby.template.depth",Integer.toString(
            io.github.ik4w4.lotus.world.LobbyTemplate.clamp(lobbyDepth()+step,
              1,(int)Cfg.lng("lobby.template.max-depth",32))));
          openLobbySetup(pl);}
        case 13->{Cfg.set("lobby.template.palette",
          io.github.ik4w4.lotus.world.LobbyTemplate.cycle(
            io.github.ik4w4.lotus.world.LobbyTemplate.PALETTES,
            lobbyPalette(),right?-1:1));openLobbySetup(pl);}
        case 14->openLobbyMaterials(pl,null);
        case 15->openLobbyProtection(pl);
        case 16->openLobbyPositions(pl);
        case 19->{Cfg.set("lobby.join-to-lobby",Boolean.toString(
          !Cfg.bool("lobby.join-to-lobby",true)));openLobbySetup(pl);}
        case 20->{if(right){Cfg.set("lobby.hologram.enabled",
            Boolean.toString(!Cfg.bool("lobby.hologram.enabled",true)));
            respawnHologram();openLobbySetup(pl);}
          else openLobbyHologram(pl);}
        case 21->{Cfg.set("lobby.particles.enabled",Boolean.toString(
          !Cfg.bool("lobby.particles.enabled",true)));openLobbySetup(pl);}
        case 22->openLobbyConfirm(pl);
        case 23->{boolean ok=snapshotLobby("lobby-backup.json");
          Lotus.msg(pl,ok?"&a\u2714 Lobby backup saved":"&c\u2716 Backup failed");
          openLobbySetup(pl);}
        case 24->{undoLobby(pl);openLobbySetup(pl);}
        case 31->{teleport(pl,lobbyLoc(),true);pl.closeContainer();}
        default->{}}});
    g.open(p);}
  void openLobbyProtection(ServerPlayer p){
    Gui g=lobbyGui(p,"&d&l\u2726 Lobby Protection","&d&lLobby Protection",
      "Lobby Setup",this::openLobbySetup,
      io.github.ik4w4.lotus.world.WorldMath.Lore.lobbyHeaderProtection(lobbyRadius()));
    g.reopen(()->openLobbyProtection(p));
    List<String> keys=new ArrayList<>(
      io.github.ik4w4.lotus.world.LobbyTemplate.PROTECTION_KEYS);
    keys.remove("damage"); // individual damage toggles only
    int[] slots={10,11,12,13,14,15,16,19,20,21,22,23,24,25,28,29};
    for(int i=0;i<keys.size()&&i<slots.length;i++){
      String k=keys.get(i);boolean on=protection(k);
      g.set(slots[i],It.make(on?"lime_dye":"gray_dye",1,
        io.github.ik4w4.lotus.world.WorldMath.Lore.protectionTitle(k),io.github.ik4w4.lotus.world.WorldMath.Lore.protectionToggle(k,on)));}
    g.onClick((pl,slot,shift,right)->{
      for(int i=0;i<keys.size()&&i<slots.length;i++)if(slot==slots[i]){
        String k=keys.get(i);boolean next=!protection(k);
        if(k.equals("damage")){
          Map<String,String> w=new LinkedHashMap<>();
          for(String sub:io.github.ik4w4.lotus.world.LobbyTemplate.DAMAGE_GROUP)
            w.put("lobby.protection."+sub,Boolean.toString(next));
          Cfg.setAll(w);
        }else Cfg.set("lobby.protection."+k,Boolean.toString(next));
        openLobbyProtection(pl);return;}});
    g.open(p);}
  void openLobbyPositions(ServerPlayer p){
    Gui g=lobbyGui(p,"&d&l\u2726 Lobby Positions","&d&lLobby Positions",
      "Lobby Setup",this::openLobbySetup,
      io.github.ik4w4.lotus.world.WorldMath.Lore.lobbyHeaderPositions(lobbyLoc()!=null));
    g.reopen(()->openLobbyPositions(p));
    g.set(10,It.make("ender_pearl",1,"&a&lSet spawn here",
      io.github.ik4w4.lotus.world.WorldMath.Lore.setSpawnCard()));
    g.set(11,It.make("armor_stand",1,"&e&lCharacter ring",
      io.github.ik4w4.lotus.world.WorldMath.Lore.ringCard(NPCS.length,Cfg.dbl("lobby.npc-ring-radius",6.0))));
    g.set(12,It.make("name_tag",1,"&e&lRespawn text",
      io.github.ik4w4.lotus.world.WorldMath.Lore.respawnTextCard()));
    g.set(13,It.make("oak_door",1,"&e&lGo to Lobby",io.github.ik4w4.lotus.world.WorldMath.Lore.goToLobbyCard()));
    for(int i=0;i<NPCS.length;i++){
      boolean set=serverKv().get("world.npc."+NPCS[i][0],null)!=null;
      g.set(19+i,It.make("armor_stand",1,
        io.github.ik4w4.lotus.world.WorldMath.Lore.titleCharacter(io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(NPCS[i][0])),
        io.github.ik4w4.lotus.world.WorldMath.Lore.characterCard(set)));}
    g.onClick((pl,slot,shift,right)->{
      switch(slot){
        case 10->{setLobbyHere(pl);ensureLobbyEntities();openLobbyPositions(pl);}
        case 11->{placeNpcRing(pl);openLobbyPositions(pl);}
        case 12->{respawnHologram();Lotus.msg(pl,"&a\u2714 Hologram respawned");
          openLobbyPositions(pl);}
        case 13->{teleport(pl,lobbyLoc(),true);pl.closeContainer();}
        default->{
          for(int i=0;i<NPCS.length;i++)if(slot==19+i){
            if(right||shift){serverKv().set("world.npc."+NPCS[i][0],null);
              Lotus.msg(pl,"&e\u2714 "+NPCS[i][0]+" NPC cleared");}
            else{serverKv().set("world.npc."+NPCS[i][0],loc(pl));
              Lotus.msg(pl,"&a\u2714 "+NPCS[i][0]+" NPC set here");}
            respawnNpcs();openLobbyPositions(pl);return;}}}});
    g.open(p);}
  void openLobbyMaterials(ServerPlayer p,String role){
    if(role==null)role="surface";
    String pickedRole=role;
    Gui g=lobbyGui(p,"&d&l\u2726 Lobby Materials","&d&lLobby Materials",
      "Lobby Setup",this::openLobbySetup,
      io.github.ik4w4.lotus.world.WorldMath.Lore.lobbyHeaderMaterials(io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(role),
        io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(roleMaterial(role))));
    g.reopen(()->openLobbyMaterials(p,pickedRole));
    List<String> roles=io.github.ik4w4.lotus.world.LobbyTemplate.ROLES;
    for(int i=0;i<roles.size();i++){
      String r=roles.get(i);
      var card=It.make(roleMaterial(r),1,
        io.github.ik4w4.lotus.world.WorldMath.Lore.titleRole(io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(r),r.equals(role)),
        io.github.ik4w4.lotus.world.WorldMath.Lore.roleCard(io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(roleMaterial(r))));
      if(r.equals(role))It.glint(card);
      g.set(10+i,card);}
    int[] matSlots={19,20,21,22,23,24,25,28,29,30,31,32,33,34,
      37,38,39,40,41,42,43};
    for(int i=0;i<GUI_MATERIALS.length&&i<matSlots.length;i++)
      g.set(matSlots[i],It.make(GUI_MATERIALS[i],1,
        io.github.ik4w4.lotus.world.WorldMath.Lore.titleMaterial(io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(GUI_MATERIALS[i])),
        io.github.ik4w4.lotus.world.WorldMath.Lore.materialCard(io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(role))));
    g.onClick((pl,slot,shift,right)->{
      for(int i=0;i<roles.size();i++)if(slot==10+i){
        if(!roles.get(i).equals(pickedRole))openLobbyMaterials(pl,roles.get(i));return;}
      for(int i=0;i<GUI_MATERIALS.length&&i<matSlots.length;i++)if(slot==matSlots[i]){
        Map<String,String> w=new LinkedHashMap<>();
        w.put("lobby.template.palette","custom");
        w.put("lobby.template.materials."+pickedRole,GUI_MATERIALS[i]);
        Cfg.setAll(w);
        Lotus.msg(pl,"&a\u2714 "+pickedRole+" &7= &f"+GUI_MATERIALS[i]
          +" &7(custom palette)");
        openLobbyMaterials(pl,pickedRole);return;}});
    g.open(p);}
  void openLobbyHologram(ServerPlayer p){
    Gui g=lobbyGui(p,"&d&l\u2726 Lobby Floating Text","&d&lLobby Floating Text",
      "Lobby Setup",this::openLobbySetup,io.github.ik4w4.lotus.world.WorldMath.Lore.lobbyHeaderHologram());
    g.reopen(()->openLobbyHologram(p));
    boolean on=Cfg.bool("lobby.hologram.enabled",true);
    g.set(10,It.make(on?"lime_dye":"gray_dye",1,"&e&lFloating text",
      io.github.ik4w4.lotus.world.WorldMath.Lore.hologramToggleCard(on)));
    g.set(11,It.make("ladder",1,
      io.github.ik4w4.lotus.world.WorldMath.Lore.titleHeight(Cfg.dbl("lobby.hologram.offset-y",3.4)),
      io.github.ik4w4.lotus.world.WorldMath.Lore.heightCard()));
    g.set(12,It.make("stick",1,
      io.github.ik4w4.lotus.world.WorldMath.Lore.titleSpacing(Cfg.dbl("lobby.hologram.line-spacing",0.28)),
      io.github.ik4w4.lotus.world.WorldMath.Lore.spacingCard()));
    // No chat prompt on the mod: lines are edited by command, so
    // this card keeps its own truthful wording.
    g.set(13,It.make("paper",1,"&a&lAdd line",
      "&7Add lines by command:",
      "&f/lotus lobby hologram line",
      "&f<n> <text>"));
    g.set(14,It.make("name_tag",1,"&e&lRespawn text",
      io.github.ik4w4.lotus.world.WorldMath.Lore.respawnTextCard()));
    List<String> lines=hologramLines();
    int[] lineSlots={19,20,21,22,23,24,25,28,29,30};
    for(int i=0;i<Math.min(lines.size(),10);i++)
      g.set(lineSlots[i],It.make("paper",1,"&e&lLine "+(i+1),
        io.github.ik4w4.lotus.world.WorldMath.Lore.previewLine(lines.get(i)),
        "&e\u25b6 Shift-click: remove line"));
    g.onClick((pl,slot,shift,right)->{
      switch(slot){
        case 10->{Cfg.set("lobby.hologram.enabled",Boolean.toString(!on));
          respawnHologram();openLobbyHologram(pl);}
        case 11->{double v=Cfg.dbl("lobby.hologram.offset-y",3.4)
            +(shift?0.5:0.1)*(right?1:-1);
          v=Math.round(v*10)/10.0;
          Cfg.set("lobby.hologram.offset-y",
            String.format(Locale.ROOT,"%.1f",Math.max(-16,Math.min(64,v))));
          respawnHologram();openLobbyHologram(pl);}
        case 12->{double v=Cfg.dbl("lobby.hologram.line-spacing",0.28)
            +(shift?0.1:0.02)*(right?1:-1);
          v=Math.round(v*100)/100.0;
          Cfg.set("lobby.hologram.line-spacing",
            String.format(Locale.ROOT,"%.2f",Math.max(0.05,Math.min(2,v))));
          respawnHologram();openLobbyHologram(pl);}
        case 14->{respawnHologram();openLobbyHologram(pl);}
        default->{
          int lineIdx=-1;
          for(int i=0;i<lineSlots.length;i++)if(slot==lineSlots[i])lineIdx=i;
          if(shift&&lineIdx>=0&&lineIdx<lines.size()){
            List<String> next=new ArrayList<>(lines);
            next.remove(lineIdx);
            serverKv().set("world.lobby.hologram.lines",
              String.join("\\n",next));
            respawnHologram();openLobbyHologram(pl);}}}});
    g.open(p);}
  void openLobbyConfirm(ServerPlayer p){
    int count=io.github.ik4w4.lotus.world.LobbyTemplate
      .count(lobbyTemplate(),lobbySize(),lobbyDepth());
    Gui g=lobbyGui(p,"&c&l\u2726 Generate Lobby?","&c&lGenerate Lobby?",
      "Lobby Setup",this::openLobbySetup,
      io.github.ik4w4.lotus.world.WorldMath.Lore.lobbyHeaderConfirm(count,
        Cfg.lng("lobby.template.max-blocks",120000)));
    g.reopen(()->openLobbyConfirm(p));
    g.set(22,It.make("lime_concrete",1,"&a&lGenerate",
      io.github.ik4w4.lotus.world.WorldMath.Lore.confirmGenerateCard(io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(lobbyTemplate()),lobbySize(),
        lobbyDepth(),io.github.ik4w4.lotus.world.WorldMath.Lore.pretty(lobbyPalette()),count,false)));
    g.onClick((pl,slot,shift,right)->{
      if(slot==22){generateLobby(pl);openLobbySetup(pl);}});
    g.open(p);}

  // ---- lobby + world admin commands ----
  boolean worldGate(ServerPlayer p,String feature){
    if(!Perm.require(p,Perm.WORLD_USE))return false;
    if(!Cfg.feat(feature)){Lotus.msg(p,Cfg.msg("feature-disabled"));return false;}
    return true;}
  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack>
      lobbyNode(){
    var node=lit("lobby").executes(c->run(c,p->{
        if(!worldGate(p,"lobby"))return;
        if(teleport(p,lobbyLoc(),true))Lotus.msg(p,"&d&l✦ Lobby");
        else Lotus.msg(p,"&c✖ No lobby yet &7· &e/lotus rtp");}));
    node.then(lit("setup").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->run(c,this::openLobbySetup)));
    node.then(lit("set").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->run(c,p->{if(!Perm.require(p,Perm.WORLD_ADMIN))return;
        setLobbyHere(p);ensureLobbyEntities();})));
    node.then(lit("generate").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->run(c,p->{if(Perm.require(p,Perm.WORLD_ADMIN))
        generateLobby(p);})));
    node.then(lit("undo").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->run(c,p->{if(Perm.require(p,Perm.WORLD_ADMIN))
        undoLobby(p);})));
    node.then(lit("backup").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->run(c,p->{if(!Perm.require(p,Perm.WORLD_ADMIN))return;
        Lotus.msg(p,snapshotLobby("lobby-backup.json")
          ?"&a✔ Lobby backup saved":"&c✖ Backup failed");})));
    node.then(lit("export").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .then(Cmd.word("name").executes(c->run(c,p->{
        if(Perm.require(p,Perm.WORLD_ADMIN))
          exportLobby(p,StringArgumentType.getString(c,"name"));}))));
    node.then(lit("import").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .then(Cmd.word("name").executes(c->run(c,p->{
        if(Perm.require(p,Perm.WORLD_ADMIN))
          importLobby(p,StringArgumentType.getString(c,"name"));}))));
    node.then(lit("info").executes(c->run(c,p->{
      Lotus.msg(p,"&b&l✦ Lobby &7· template &f"+lobbyTemplate()
        +" &7· size &f"+lobbySize()+" &7· depth &f"+lobbyDepth()
        +" &7· palette &f"+lobbyPalette());
      Lotus.msg(p,"&7Spawn &f"+(serverKv().get("world.lobby",null)==null
        ?"not set":"set")+" &7· radius &f"+lobbyRadius()
        +" &7· join-to-lobby "+(Cfg.bool("lobby.join-to-lobby",true)
          ?"&aON":"&cOFF")+" &7· blocks &f"
        +io.github.ik4w4.lotus.world.LobbyTemplate
          .count(lobbyTemplate(),lobbySize(),lobbyDepth()));})));
    node.then(lit("template").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .then(Cmd.word("type","void-island","flat","platform","none")
        .executes(c->run(c,p->{if(!Perm.require(p,Perm.WORLD_ADMIN))return;
          String t=io.github.ik4w4.lotus.world.LobbyTemplate.normalize(
            StringArgumentType.getString(c,"type"));
          if(t==null){Lotus.msg(p,"&c✖ Template: &fvoid-island flat platform none");return;}
          Cfg.set("lobby.template.type",t);
          Lotus.msg(p,"&a✔ Template &f"+t);}))));
    node.then(lit("size").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .then(Commands.argument("n",Cmd.longArg(1,256))
        .executes(c->run(c,p->{if(!Perm.require(p,Perm.WORLD_ADMIN))return;
          int v=io.github.ik4w4.lotus.world.LobbyTemplate.clamp(
            (int)com.mojang.brigadier.arguments.LongArgumentType.getLong(c,"n"),
            (int)Cfg.lng("lobby.template.min-size",4),
            (int)Cfg.lng("lobby.template.max-size",48));
          Cfg.set("lobby.template.size",Integer.toString(v));
          Lotus.msg(p,"&a✔ Lobby size &f"+v);}))));
    node.then(lit("depth").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .then(Commands.argument("n",Cmd.longArg(1,256))
        .executes(c->run(c,p->{if(!Perm.require(p,Perm.WORLD_ADMIN))return;
          int v=io.github.ik4w4.lotus.world.LobbyTemplate.clamp(
            (int)com.mojang.brigadier.arguments.LongArgumentType.getLong(c,"n"),
            1,(int)Cfg.lng("lobby.template.max-depth",32));
          Cfg.set("lobby.template.depth",Integer.toString(v));
          Lotus.msg(p,"&a✔ Lobby depth &f"+v);}))));
    node.then(lit("palette").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .then(Cmd.word("name","lotus","classic","desert","nether","end","custom")
        .executes(c->run(c,p->{if(!Perm.require(p,Perm.WORLD_ADMIN))return;
          String pal=io.github.ik4w4.lotus.world.LobbyTemplate
            .normalizePalette(StringArgumentType.getString(c,"name"));
          if(pal==null){Lotus.msg(p,"&c✖ Palette: &flotus classic desert nether end custom");return;}
          Cfg.set("lobby.template.palette",pal);
          Lotus.msg(p,"&a✔ Palette &f"+pal);}))));
    node.then(lit("material").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .then(Cmd.word("role","surface","subsurface","core","trim","accent","path")
        .then(Cmd.word("mat").executes(c->run(c,p->{
          if(!Perm.require(p,Perm.WORLD_ADMIN))return;
          String role=StringArgumentType.getString(c,"role")
            .toLowerCase(Locale.ROOT);
          String mat=StringArgumentType.getString(c,"mat")
            .toLowerCase(Locale.ROOT);
          Map<String,String> w=new LinkedHashMap<>();
          w.put("lobby.template.palette","custom");
          w.put("lobby.template.materials."+role,mat);
          Cfg.setAll(w);
          Lotus.msg(p,"&a✔ "+role+" &7= &f"+mat+" &7(custom palette)");})))));
    node.then(lit("protection").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->run(c,p->{if(Perm.require(p,Perm.WORLD_ADMIN))
        openLobbyProtection(p);}))
      .then(Cmd.word("key",io.github.ik4w4.lotus.world.LobbyTemplate
          .PROTECTION_KEYS.toArray(new String[0]))
        .then(Cmd.word("state","on","off").executes(c->run(c,p->{
          if(!Perm.require(p,Perm.WORLD_ADMIN))return;
          String k=StringArgumentType.getString(c,"key")
            .toLowerCase(Locale.ROOT);
          boolean on=StringArgumentType.getString(c,"state")
            .equalsIgnoreCase("on");
          if(!io.github.ik4w4.lotus.world.LobbyTemplate
              .PROTECTION_KEYS.contains(k)){
            Lotus.msg(p,"&c✖ Unknown protection key &f"+k);return;}
          if(k.equals("damage")){
            Map<String,String> w=new LinkedHashMap<>();
            for(String sub:io.github.ik4w4.lotus.world.LobbyTemplate.DAMAGE_GROUP)
              w.put("lobby.protection."+sub,Boolean.toString(on));
            Cfg.setAll(w);
          }else Cfg.set("lobby.protection."+k,Boolean.toString(on));
          Lotus.msg(p,"&a✔ Protection &f"+k+" &7is now "
            +(on?"&aON":"&cOFF"));})))));
    node.then(lit("spawn").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->run(c,p->{if(!Perm.require(p,Perm.WORLD_ADMIN))return;
        setLobbyHere(p);ensureLobbyEntities();})));
    node.then(lit("npcring").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->run(c,p->{if(Perm.require(p,Perm.WORLD_ADMIN))
        placeNpcRing(p);})));
    var npc=lit("npc").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->run(c,p->{if(Perm.require(p,Perm.WORLD_ADMIN))
        openLobbyPositions(p);}));
    for(String[] def:NPCS){
      String type=def[0];
      npc.then(lit(type)
        .executes(c->run(c,p->{if(!Perm.require(p,Perm.WORLD_ADMIN))return;
          serverKv().set("world.npc."+type,loc(p));respawnNpcs();
          Lotus.msg(p,"&a✔ "+type+" NPC set here");}))
        .then(lit("clear").executes(c->run(c,p->{
          if(!Perm.require(p,Perm.WORLD_ADMIN))return;
          serverKv().set("world.npc."+type,null);respawnNpcs();
          Lotus.msg(p,"&e✔ "+type+" NPC cleared");}))));}
    node.then(npc);
    node.then(lit("hologram").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->run(c,p->{if(Perm.require(p,Perm.WORLD_ADMIN))
        openLobbyHologram(p);}))
      .then(lit("on").executes(c->run(c,p->{
        if(!Perm.require(p,Perm.WORLD_ADMIN))return;
        Cfg.set("lobby.hologram.enabled","true");respawnHologram();
        Lotus.msg(p,"&a✔ Hologram ON");})))
      .then(lit("off").executes(c->run(c,p->{
        if(!Perm.require(p,Perm.WORLD_ADMIN))return;
        Cfg.set("lobby.hologram.enabled","false");respawnHologram();
        Lotus.msg(p,"&e✔ Hologram OFF");})))
      .then(lit("respawn").executes(c->run(c,p->{
        if(!Perm.require(p,Perm.WORLD_ADMIN))return;
        respawnHologram();Lotus.msg(p,"&a✔ Hologram respawned");})))
      .then(lit("line").then(Commands.argument("n",Cmd.longArg(1,8))
        .then(Commands.argument("text",Cmd.greedyArg())
          .executes(c->run(c,p->{
            if(!Perm.require(p,Perm.WORLD_ADMIN))return;
            int n=(int)com.mojang.brigadier.arguments.LongArgumentType
              .getLong(c,"n");
            String text=StringArgumentType.getString(c,"text");
            List<String> lines=new ArrayList<>(hologramLines());
            while(lines.size()<n)lines.add("");
            lines.set(n-1,text);
            serverKv().set("world.lobby.hologram.lines",
              String.join("\\n",lines));
            respawnHologram();
            Lotus.msg(p,"&a✔ Hologram line "+n+" set");}))))));
    return node;}
  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack>
      worldAdminNode(){
    var node=lit("world").requires(Cmd.perm(Perm.WORLD_ADMIN))
      .executes(c->Cmd.usage(c.getSource(),
        "&d&l✦ World admin",
        "&e/lotus world setlobby &7· &e/lotus world setsurvival",
        "&e/lotus world lobby &7· &e/lotus world npc",
        "&e/lotus world claim &7<list|remove <id>>",
        "&e/lotus world cooldowns reset &7<player>",
        "&e/lotus world boss reset &7<player>",
        "&e/lotus world reload"));
    node.then(lit("setlobby").executes(c->run(c,p->{
      if(!Perm.require(p,Perm.WORLD_ADMIN))return;
      setLobbyHere(p);ensureLobbyEntities();})));
    node.then(lit("setsurvival").executes(c->run(c,p->{
      if(!Perm.require(p,Perm.WORLD_ADMIN))return;
      serverKv().set("world.spawn",loc(p));
      Lotus.msg(p,"&a✔ Survival spawn set here.");})));
    node.then(lit("lobby").executes(c->run(c,p->{
      if(Perm.require(p,Perm.WORLD_ADMIN))openLobbySetup(p);})));
    node.then(lit("npc").executes(c->run(c,p->{
      if(Perm.require(p,Perm.WORLD_ADMIN))placeNpcRing(p);})));
    node.then(claimAdminNode());
    node.then(bossAdminNode());
    node.then(lit("cooldowns").then(lit("reset").then(Cmd.player()
      .executes(c->{
        if(!Perm.require(c.getSource(),Perm.WORLD_ADMIN))return 0;
        ServerPlayer t=Cmd.requirePlayer(c.getSource(),
          StringArgumentType.getString(c,"player"));
        if(t==null)return 0;
        rtpAt.remove(t.getUUID());backAt.remove(t.getUUID());
        c.getSource().sendSystemMessage(Txt.c(
          "&a✔ Cooldowns reset for &f"+t.getScoreboardName()));
        return 1;}))));
    node.then(lit("reload").executes(c->{
      if(!Perm.require(c.getSource(),Perm.WORLD_ADMIN))return 0;
      Cfg.reload();ensureLobbyEntities();
      c.getSource().sendSystemMessage(Txt.c(Cfg.msg("reloaded")));
      return 1;}));
    return node;}
  com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack>
      claimAdminNode(){
    var node=lit("claim").requires(Cmd.perm(Perm.WORLD_ADMIN));
    node.then(lit("list").executes(c->{
      if(!Perm.require(c.getSource(),Perm.WORLD_ADMIN))return 0;
      if(claims.isEmpty())c.getSource().sendSystemMessage(
        Txt.c("&eNo claims."));
      for(int i=0;i<claims.size();i++){Claim cl=claims.get(i);
        c.getSource().sendSystemMessage(Txt.c("&f#"+(i+1)+" &f"
          +cl.ownerName()+" &b"+cl.dim()+" &7· &f"+cl.box().width()
          +"x"+cl.box().depth()+" &7· &6"+fmt(cl.cost())+" Coins"));}
      return 1;}));
    node.then(lit("remove")
      .then(Commands.argument("id",Cmd.longArg(1)).executes(c->{
        if(!Perm.require(c.getSource(),Perm.WORLD_ADMIN))return 0;
        int id=(int)com.mojang.brigadier.arguments.LongArgumentType
          .getLong(c,"id");
        if(id<1||id>claims.size()){
          c.getSource().sendSystemMessage(Txt.c(
            "&c✖ Claim id &f"+id+" &cnot found · &e/lotus world claim list"));
          return 0;}
        Claim cl=claims.remove(id-1);
        saveRegistry();
        // Drop it from the owner's stored list too.
        Data od=Data.of(cl.owner());
        StringBuilder kept=new StringBuilder();
        for(String e:od.get("world.claims","").split(";")){
          if(e.isBlank())continue;String[] a=e.split(",");
          if(a.length>=6&&a[0].equals(cl.dim())
              &&Integer.parseInt(a[1])==cl.box().minX
              &&Integer.parseInt(a[2])==cl.box().minZ
              &&Integer.parseInt(a[3])==cl.box().maxX
              &&Integer.parseInt(a[4])==cl.box().maxZ)continue;
          if(kept.length()>0)kept.append(';');kept.append(e);}
        od.set("world.claims",kept.toString());
        long refund=WorldMath.claimRefund(cl.cost(),claimRefundPct());
        od.give(refund);
        c.getSource().sendSystemMessage(Txt.c("&a✔ Claim #"+id
          +" removed &7· &a+"+fmt(refund)+" Coins refunded to &f"+cl.ownerName()));
        return 1;})));
    return node;}

}
