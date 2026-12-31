package io.github.ik4w4.lotus.platform;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.level.ServerPlayer;
import java.util.*;
/** Granular permission nodes, same names/defaults/parents as the
 *  Paper plugin.yml tree. Fabric/NeoForge vanilla has no permission
 *  plugin, so resolution is: explicit config override
 *  (permissions: lotus.chance.gamble: false in lotus/config.yml,
 *  parent nodes expand like Paper children) -> Paper default
 *  (use nodes everyone, admin/others nodes op, rank flags and
 *  claim.bypass/homes.* above guest nobody). Console always passes.
 *  An explicit false on a parent (lotus.admin / lotus.player)
 *  revokes its whole subtree unless the child is set true. */
public final class Perm {
  private Perm(){}
  public static final String PLAYER="lotus.player",USE="lotus.use",
    ADMIN="lotus.admin",BALANCE_OTHERS="lotus.balance.others",
    LEVEL_OTHERS="lotus.level.others",
    SKILLS_USE="lotus.skills.use",SKILLS_ADMIN="lotus.skills.admin",
    SHOP_USE="lotus.shop.use",SHOP_ADMIN="lotus.shop.admin",
    WORLD_USE="lotus.world.use",WORLD_ADMIN="lotus.world.admin",
    WORLD_BOSS="lotus.world.boss",
    ENCHANTS_USE="lotus.enchants.use",ENCHANTS_ADMIN="lotus.enchants.admin",
    CHANCE_USE="lotus.chance.use",CHANCE_CRATE="lotus.chance.crate",CHANCE_GAMBLE="lotus.chance.gamble",
    CHANCE_ADMIN="lotus.chance.admin",
    PETS_USE="lotus.pets.use",PETS_ADMIN="lotus.pets.admin",
    CLAIM_BYPASS="lotus.claim.bypass",
    HOMES_GUEST="lotus.homes.guest",HOMES_FRIEND="lotus.homes.friend",
    HOMES_VIP="lotus.homes.vip",HOMES_ADMIN="lotus.homes.admin";
  /** Paper children of lotus.player (default true). */
  static final Set<String> PLAYER_CHILDREN=Set.of(USE,SKILLS_USE,SHOP_USE,
    WORLD_USE,WORLD_BOSS,ENCHANTS_USE,CHANCE_USE,CHANCE_CRATE,CHANCE_GAMBLE,PETS_USE,HOMES_GUEST);
  /** Paper children of lotus.admin (default op). */
  static final Set<String> ADMIN_CHILDREN=Set.of(USE,SKILLS_USE,SHOP_USE,
    WORLD_USE,WORLD_BOSS,ENCHANTS_USE,CHANCE_USE,CHANCE_CRATE,CHANCE_GAMBLE,PETS_USE,
    SKILLS_ADMIN,SHOP_ADMIN,WORLD_ADMIN,ENCHANTS_ADMIN,CHANCE_ADMIN,
    PETS_ADMIN,BALANCE_OTHERS,LEVEL_OTHERS,CLAIM_BYPASS,HOMES_ADMIN);
  /** Module admin nodes also grant their use node (Paper children). */
  static final Map<String,String> ADMIN_OF=Map.of(
    SKILLS_USE,SKILLS_ADMIN,SHOP_USE,SHOP_ADMIN,WORLD_USE,WORLD_ADMIN,WORLD_BOSS,WORLD_ADMIN,
    ENCHANTS_USE,ENCHANTS_ADMIN,CHANCE_USE,CHANCE_ADMIN,
    CHANCE_GAMBLE,CHANCE_ADMIN,PETS_USE,PETS_ADMIN,
    CLAIM_BYPASS,WORLD_ADMIN,HOMES_ADMIN,WORLD_ADMIN);
  /** Default true for everyone (Paper default: true). */
  static final Set<String> DEFAULT_TRUE=Set.of(PLAYER,USE,SKILLS_USE,
    SHOP_USE,WORLD_USE,WORLD_BOSS,ENCHANTS_USE,CHANCE_USE,CHANCE_CRATE,CHANCE_GAMBLE,PETS_USE,
    HOMES_GUEST);
  /** Default op only (Paper default: op). Everything else (rank
   *  flags, claim.bypass, homes.friend/vip/admin) defaults false. */
  static final Set<String> DEFAULT_OP=Set.of(ADMIN,SKILLS_ADMIN,
    SHOP_ADMIN,WORLD_ADMIN,ENCHANTS_ADMIN,CHANCE_ADMIN,PETS_ADMIN,
    BALANCE_OTHERS,LEVEL_OTHERS);
  public static boolean isAdminNode(String node){
    return DEFAULT_OP.contains(node);}
  /** Config override for one node, or null when unset. */
  static Boolean override(String node){
    String v=Cfg.get("permissions."+node,null);
    if(v==null)return null;
    if("true".equalsIgnoreCase(v.trim()))return Boolean.TRUE;
    if("false".equalsIgnoreCase(v.trim()))return Boolean.FALSE;
    return null;}
  public static boolean has(ServerPlayer p,String node){
    if(p==null)return true; // console
    Boolean own=override(node);
    if(own!=null)return own;
    // lotus.world.boss is a child of lotus.world.use (Paper).
    if(WORLD_BOSS.equals(node)){Boolean u=override(WORLD_USE);
      if(u!=null)return u;}
    // Parent overrides expand like Paper children.
    if(ADMIN_CHILDREN.contains(node)||ADMIN.equals(node)){
      Boolean a=override(ADMIN); if(a!=null)return a;}
    if(PLAYER_CHILDREN.contains(node)||PLAYER.equals(node)){
      Boolean pl=override(PLAYER); if(pl!=null)return pl;}
    String adminOf=ADMIN_OF.get(node);
    if(adminOf!=null){Boolean a=override(adminOf); if(a!=null&&a)return true;}
    // Granular sub-nodes (lotus.chance.admin.key) inherit the parent.
    int dot=node.lastIndexOf('.');
    if(dot>0&&DEFAULT_OP.contains(node.substring(0,dot)))
      return has(p,node.substring(0,dot));
    if(DEFAULT_TRUE.contains(node))return true;
    if(DEFAULT_OP.contains(node))return Lotus.isOp(p);
    return false; // rank flags / bypass / homes tiers: grant in config
  }
  public static boolean has(CommandSourceStack src,String node){
    ServerPlayer p=src==null?null:src.getPlayer();
    return p==null||has(p,node);}
  /** Gate with the shared no-permission message. */
  public static boolean require(ServerPlayer p,String node){
    if(has(p,node))return true;
    Lotus.msg(p,Cfg.msg("no-permission")); return false;}
  public static boolean require(CommandSourceStack src,String node){
    if(has(src,node))return true;
    src.sendSystemMessage(Txt.c(Cfg.msg("no-permission"))); return false;}
  /** Home limit from the highest granted homes node (Paper:
   *  guest 1, friend 2, vip/admin 5). Op counts as admin tier. */
  public static int homeLimit(ServerPlayer p){
    // Paper homes.limits.* / homes.default-limit (defaults 5/5/2/1).
    if(has(p,HOMES_ADMIN)||Lotus.isOp(p))
      return (int)Math.max(0,Cfg.lng("homes.limits.admin",5));
    if(has(p,HOMES_VIP))return (int)Math.max(0,Cfg.lng("homes.limits.vip",5));
    if(has(p,HOMES_FRIEND))
      return (int)Math.max(0,Cfg.lng("homes.limits.friend",2));
    return (int)Math.max(0,Cfg.lngAny(1,"homes.limits.guest","homes.default-limit"));}
}
