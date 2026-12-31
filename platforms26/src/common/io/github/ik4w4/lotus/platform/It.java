package io.github.ik4w4.lotus.platform;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.*;
import net.minecraft.world.item.component.*;
import java.util.*;
/** Item builder: material id ("diamond" / "minecraft:diamond"), name, lore, PDC-like tag. */
public final class It {
  private It(){}
  public static Item item(String id){String s=id.toLowerCase(Locale.ROOT);
    if(!s.contains(":"))s="minecraft:"+s;
    Item it=BuiltInRegistries.ITEM.getValue(Identifier.parse(s));
    return it==null?Items.STONE:it;}
  /** True when the id is a real item (config validation). */
  public static boolean exists(String id){
    if(id==null||id.isBlank())return false;
    String s=id.trim().toLowerCase(Locale.ROOT);
    if(!s.contains(":"))s="minecraft:"+s;
    try{Item it=BuiltInRegistries.ITEM.getValue(Identifier.parse(s));
      return it!=null&&it!=Items.AIR;}
    catch(Exception e){return false;}}
  public static String idOf(ItemStack st){Identifier k=BuiltInRegistries.ITEM.getKey(st.getItem());
    return k==null?"minecraft:air":k.toString();}
  /** Compact lore: hard max 8 lines, at most one blank, duplicates dropped.
   *  Named items (GUI cards / keys) hide vanilla attribute/enchant lore;
   *  unnamed real items keep vanilla tooltip untouched. */
  public static String[] compactLore(String... lore){
    if(lore==null)return new String[0];
    List<String> out=new ArrayList<>(); boolean blank=false;
    for(String s:lore){if(s==null)continue;
      if(s.isBlank()){if(blank||out.isEmpty())continue;blank=true;out.add("");continue;}
      if(out.contains(s))continue; out.add(s);}
    while(!out.isEmpty()&&out.get(out.size()-1).isBlank())out.remove(out.size()-1);
    if(out.size()>8){List<String> cut=new ArrayList<>(out.subList(0,5));
      cut.addAll(out.subList(out.size()-3,out.size()));out=cut;}
    return out.toArray(new String[0]);}
  public static ItemStack make(String mat,int count,String name,String... lore){
    ItemStack st=new ItemStack(item(mat),Math.max(1,Math.min(64,count)));
    if(name!=null&&name.isBlank())st.set(DataComponents.TOOLTIP_DISPLAY,hideAll());
    if(name!=null&&!name.isBlank()){st.set(DataComponents.CUSTOM_NAME,Txt.c(name));
      st.set(DataComponents.TOOLTIP_DISPLAY,TooltipDisplay.DEFAULT
        .withHidden(DataComponents.ATTRIBUTE_MODIFIERS,true)
        .withHidden(DataComponents.ENCHANTMENTS,true)
        .withHidden(DataComponents.STORED_ENCHANTMENTS,true)
        .withHidden(DataComponents.UNBREAKABLE,true)
        .withHidden(DataComponents.CAN_PLACE_ON,true)
        .withHidden(DataComponents.CAN_BREAK,true)
        .withHidden(DataComponents.DYED_COLOR,true)
        .withHidden(DataComponents.TRIM,true));}
    String[] compact=compactLore(lore);
    if(compact.length>0){List<Component> l=new ArrayList<>();
      for(String s:compact)l.add(Txt.c(s)); st.set(DataComponents.LORE,new ItemLore(l));}
    return st;}
  public static ItemStack tag(ItemStack st,String key,String val){
    CompoundTag t=new CompoundTag(); CustomData cd=st.get(DataComponents.CUSTOM_DATA);
    if(cd!=null)t=cd.copyTag();
    if(val==null)t.remove("lotus_"+key); else t.putString("lotus_"+key,val);
    st.set(DataComponents.CUSTOM_DATA,CustomData.of(t)); return st;}
  public static String tag(ItemStack st,String key){
    CustomData cd=st.get(DataComponents.CUSTOM_DATA);
    return cd==null?null:cd.copyTag().getString("lotus_"+key).orElse(null);}
  /**
   * Insert into main inventory (slots 0-35) manually: merge matching
   * stacks, then empty slots. NEVER Inventory.add(): in creative
   * (hasInfiniteMaterials) vanilla add() silently deletes the whole
   * leftover stack when nothing fits, so full-inventory crate loot
   * vanished instead of going pending. Mutates stack to the leftover
   * count and returns it.
   */
  public static int give(net.minecraft.server.level.ServerPlayer p, ItemStack stack){
    if(stack==null||stack.isEmpty())return 0;
    net.minecraft.world.entity.player.Inventory inv=p.getInventory();
    int max=Math.max(1,stack.getMaxStackSize());
    for(int i=0;i<36&&stack.getCount()>0;i++){
      ItemStack cur=inv.getItem(i);
      if(cur.isEmpty()||cur.getCount()>=max)continue;
      if(!ItemStack.isSameItemSameComponents(cur,stack))continue;
      int move=Math.min(max-cur.getCount(),stack.getCount());
      cur.grow(move); stack.shrink(move);}
    for(int i=0;i<36&&stack.getCount()>0;i++){
      if(!inv.getItem(i).isEmpty())continue;
      int move=Math.min(max,stack.getCount());
      ItemStack put=stack.copy(); put.setCount(move);
      inv.setItem(i,put); stack.shrink(move);}
    return stack.getCount();}
  /** TooltipDisplay ctor gained a boolean in 26.4.1; build by arity. */
  static TooltipDisplay hideAll(){
    try{for(var c:TooltipDisplay.class.getConstructors()){
      Object[] a=new Object[c.getParameterCount()];
      for(int i=0;i<a.length;i++)a[i]=c.getParameterTypes()[i]==boolean.class
        ?Boolean.TRUE:new java.util.LinkedHashSet<>();
      return (TooltipDisplay)c.newInstance(a);}}
    catch(Exception e){} return TooltipDisplay.DEFAULT;}
  public static ItemStack glint(ItemStack st){
    st.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE,true);return st;}
  public static boolean isTagged(ItemStack st,String key,String val){return val.equals(tag(st,key));}
  /** Full-stack serialize (any item: enchanted/named/damaged/filled
   *  shulker), same rule as Paper backpack Bukkit serialization.
   *  Base64 of unnamed NBT via ItemStack.CODEC + registry ops. */
  public static String encode(ItemStack st){
    try{
      var ops=Lotus.server!=null
        ?net.minecraft.resources.RegistryOps.create(
            net.minecraft.nbt.NbtOps.INSTANCE,Lotus.server.registryAccess())
        :net.minecraft.nbt.NbtOps.INSTANCE;
      net.minecraft.nbt.Tag t=ItemStack.CODEC.encodeStart(ops,st)
        .result().orElse(null);
      if(t==null)return null;
      java.io.ByteArrayOutputStream b=new java.io.ByteArrayOutputStream();
      net.minecraft.nbt.NbtIo.writeUnnamedTag(t,
        new java.io.DataOutputStream(b));
      return java.util.Base64.getEncoder().encodeToString(b.toByteArray());
    }catch(Exception e){return null;}}
  public static ItemStack decode(String s){
    try{
      byte[] b=java.util.Base64.getDecoder().decode(s);
      net.minecraft.nbt.Tag t=net.minecraft.nbt.NbtIo.readUnnamedTag(
        new java.io.DataInputStream(new java.io.ByteArrayInputStream(b)),
        net.minecraft.nbt.NbtAccounter.unlimitedHeap());
      var ops=Lotus.server!=null
        ?net.minecraft.resources.RegistryOps.create(
            net.minecraft.nbt.NbtOps.INSTANCE,Lotus.server.registryAccess())
        :net.minecraft.nbt.NbtOps.INSTANCE;
      return ItemStack.CODEC.parse(ops,t).result().orElse(null);
    }catch(Exception e){return null;}}
}
