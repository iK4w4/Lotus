package io.github.ik4w4.lotus.platform;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.*;
import net.minecraft.world.entity.player.*;
import net.minecraft.world.inventory.*;
import net.minecraft.world.item.ItemStack;
import java.util.*;
import java.util.concurrent.*;
/** Chest GUI, GUI-STANDARD slots: header 4, back 45, prev 47, info 49, next 51, close 53.
 *  Clicks never move items. Handler gets (player, slot, shift, right).
 *
 *  Navigation is a real per-player history stack, not a hardcoded
 *  parent: Back returns to the screen the player actually came
 *  from (Menu -> Backpack backs to Menu, Shop -> Backpack backs
 *  to Shop), and the Back label names that real parent. The
 *  back(label, action) pair is only the fallback for a direct
 *  command open with no history. Refreshes/pagination (same nav
 *  key) replace the top entry instead of stacking duplicates.
 *  Opening from chat (no GUI open) resets history, so a stale
 *  stack can never send Back somewhere the player was not. */
public final class Gui {
  public interface Click{void on(ServerPlayer p,int slot,boolean shift,boolean right);}
  final int rows; final String title; final SimpleContainer inv; Click click;
  String key; String label; String backLabel; Runnable backAction; Runnable reopen;
  Runnable closeAction; AbstractContainerMenu menu;
  int storageSlots=-1; Runnable storageChanged;
  static final Map<UUID,Deque<Gui>> NAV=new ConcurrentHashMap<>();
  public Gui(int rows,String title){this.rows=6;this.title=title;this.inv=new SimpleContainer(54);
    this.key=Txt.strip(title); this.label=cleanLabel(title);}
  /** Stable identity for history de-dupe (pagination/refresh = same key). */
  public Gui key(String k){key=k;return this;}
  /** Short name shown in the next screen's "Back to X" label. */
  public Gui label(String l){label=l;return this;}
  /** How to rebuild this screen fresh when Back lands on it. */
  public Gui reopen(Runnable r){reopen=r;return this;}
  static String cleanLabel(String t){
    String s=Txt.strip(t).replace("✦","").trim();
    int p=s.indexOf('('); if(p>0)s=s.substring(0,p).trim();
    return s.isEmpty()?"Menu":s;}
  public Gui set(int slot,ItemStack st){inv.setItem(slot,st);return this;}
  public ItemStack slotItem(int slot){return inv.getItem(slot);}
  public Gui onClick(Click c){click=c;return this;}
  /** Fires when this screen is removed for any reason (Esc, Back,
   *  Close, replaced). Animation GUIs settle their pending reward
   *  here, exactly once. */
  public Gui onClose(Runnable r){closeAction=r;return this;}
  /** Real-storage screen (backpack), same click rules as Paper:
   *  slots [0,slots) + player inventory move freely (pick up, place,
   *  swap, number-key, offhand, throw, drag); locked/nav slots
   *  [slots,54) never move, plain clicks go to the handler
   *  (Back/Close/Unlock); shift-click is a manual transfer so it
   *  can never land on a locked slot; collect/clone never run.
   *  changed fires after every move and on removal (save). */
  public Gui storage(int slots,Runnable changed){
    storageSlots=slots; storageChanged=changed; return this;}
  void storageSave(){if(storageChanged!=null)
    try{storageChanged.run();}catch(Throwable ignored){}}
  /** Live slot update for spin animations (syncs to the client). */
  public Gui update(int slot,ItemStack st){
    inv.setItem(slot,st);
    if(menu!=null)menu.broadcastChanges();
    return this;}
  /** SkyBlock frame: black border, purple corners + header accents,
   *  uniform gray inner (contrast so cards + locked coal stay
   *  readable), header 4, Close barrier 53. Back arrow 45 via back(). */
  public Gui frame(String headerMat,String headerName,String... headerLore){
    // Paper gui.filler.* (merged suite-wide on mods).
    String borderMat=Cfg.mat("gui.filler.border","black_stained_glass_pane");
    String checkerMat=Cfg.mat("gui.filler.checker","gray_stained_glass_pane");
    String cornerMat=Cfg.mat("gui.filler.corner","purple_stained_glass_pane");
    String fillerName=Cfg.get("gui.filler.name"," ");
    for(int i=0;i<rows*9;i++){int r=i/9,col=i%9;
      boolean border=r==0||r==rows-1||col==0||col==8;
      String m=border?borderMat:checkerMat;
      if(i==0||i==8)
        m=cornerMat;
      inv.setItem(i,It.make(m,1,fillerName));}
    inv.setItem(4,It.make(headerMat,1,headerName,headerLore));
    if(rows==6)inv.setItem(53,It.make("barrier",1,"&c✖ Close","&e▶ Click to close"));
    return this;}
  /** Fallback parent for direct opens; real history wins when present. */
  public Gui back(String to,Runnable action){
    backLabel=to; backAction=action;
    if(rows==6)inv.setItem(45,backItem(to));
    return this;}
  /** Paper gui.back.name/lore with {destination}. */
  static ItemStack backItem(String to){
    return It.make("arrow",1,
      Cfg.fill(Cfg.get("gui.back.name","&e← Back to {destination}"),
        "destination",to),
      Cfg.textList("gui.back.lore",List.of("&e▶ Click to go back"),
        "destination",to).toArray(new String[0]));}
  /** Play gui.sounds.<key> (Bukkit enum name or vanilla id;
   *  "none" = silent, bad name = click fallback, Paper rule). */
  public static void sound(ServerPlayer p,String key){
    String base="gui.sounds."+key;
    String name=Cfg.get(base+".sound",Cfg.get(base,"UI_BUTTON_CLICK"));
    if(name==null||name.isBlank()||name.equalsIgnoreCase("none"))return;
    float vol=(float)Math.max(0,Math.min(2,Cfg.dbl(base+".volume",0.6)));
    float pitch=(float)Math.max(0.5,Math.min(2,Cfg.dbl(base+".pitch",1.2)));
    net.minecraft.sounds.SoundEvent e=soundEvent(name);
    if(e!=null)p.playSound(e,vol,pitch);}
  static net.minecraft.sounds.SoundEvent soundEvent(String name){
    String n=name.trim().toLowerCase(java.util.Locale.ROOT);
    String id=switch(n){
      case "ui_button_click"->"ui.button.click";
      case "entity_player_levelup"->"entity.player.levelup";
      case "entity_villager_no"->"entity.villager.no";
      case "entity_experience_orb_pickup"->"entity.experience_orb.pickup";
      case "entity_enderman_teleport"->"entity.enderman.teleport";
      default->n.contains(".")||n.contains(":")?n
        :n.replace('_','.');};
    if(!id.contains(":"))id="minecraft:"+id;
    try{return net.minecraft.core.registries.BuiltInRegistries
        .SOUND_EVENT.getValue(net.minecraft.resources.Identifier.parse(id));}
    catch(Exception e){return net.minecraft.sounds.SoundEvents
        .UI_BUTTON_CLICK.value();}}
  /** Label-only back (legacy): history still applies, fallback = close. */
  public Gui back(String to){return back(to,null);}
  /** Standard pagination: Prev 47 / Page 49 / Next 51 (dead = gray pane). */
  public Gui page(int page,int pages){
    if(rows!=6)return this;
    inv.setItem(47,page>0?It.make("arrow",1,"&e◀ Previous Page","&e▶ Click for the previous page")
      :It.make("gray_stained_glass_pane",1,"&7◀ Previous Page","&7First page"));
    inv.setItem(49,It.make("book",page+1,"&ePage "+(page+1)+" &7/ "+pages));
    inv.setItem(51,page<pages-1?It.make("spectral_arrow",1,"&eNext Page ▶",
      "&e▶ Click for the next page")
      :It.make("gray_stained_glass_pane",1,"&7Next Page ▶","&7Last page"));
    return this;}
  /** Centred spaced slots for n cards across interior rows 2-3
   *  (cols 1-7): 1->[22], 2->[21,23], 3->[20,22,24],
   *  4->[19,21,23,25], 5->[20,22,24,30,32], 6->[20,22,24,29,31,33],
   *  7->[10,12,14,16,20,22,24]. Always symmetric around col 4. */
  public static int[] spaced(int n){
    return switch(Math.max(0,Math.min(7,n))){
      case 0->new int[0]; case 1->new int[]{22}; case 2->new int[]{21,23};
      case 3->new int[]{20,22,24}; case 4->new int[]{19,21,23,25};
      case 5->new int[]{20,22,24,30,32}; case 6->new int[]{20,22,24,29,31,33};
      default->new int[]{10,12,14,16,20,22,24};};}
  /** Symmetric grid for n cards: <=7 spaced, <=14 dense row1 +
   *  spaced row2, <=21/28 dense roadmap rows. Never left-aligned. */
  public static int[] grid(int n){
    if(n<=7)return spaced(n);
    if(n<=14){int[] a=centeredRow(1,7),b=spaced(n-7),out=new int[n];
      System.arraycopy(a,0,out,0,7);
      // spaced() row2 slots are 19-25 for counts<=4, else 20-33: keep row2 only
      int[] row2=switch(n-7){case 1->new int[]{22};case 2->new int[]{21,23};
        case 3->new int[]{20,22,24};case 4->new int[]{19,21,23,25};
        case 5->new int[]{20,21,22,23,24};case 6->new int[]{19,20,21,22,23,24};
        default->new int[]{19,20,21,22,23,24,25};};
      System.arraycopy(row2,0,out,7,n-7);return out;}
    int rows=n<=21?3:4;int[] out=new int[n];int i=0;
    for(int r=1;r<=rows&&i<n;r++)for(int c=1;c<=7&&i<n;c++)out[i++]=r*9+c;
    return out;}
  /** Centred contiguous slots in one interior row (row 1-4, n<=7). */
  public static int[] centeredRow(int row,int n){
    n=Math.max(0,Math.min(7,n)); int[] out=new int[n];
    int start=row*9+1+(7-n)/2;
    for(int i=0;i<n;i++)out[i]=start+i;
    return out;}
  public static void clearNav(ServerPlayer p){NAV.remove(p.getUUID());}
  void goBack(ServerPlayer p){
    Deque<Gui> stack=NAV.get(p.getUUID());
    if(stack!=null){
      // Drop self (and anything above it, should not happen).
      while(!stack.isEmpty()&&stack.peek()!=this)stack.pop();
      if(!stack.isEmpty())stack.pop();
      Gui parent=stack.peek();
      if(parent!=null){
        if(parent.reopen!=null){parent.reopen.run();return;}
        parent.open(p);return;}}
    if(backAction!=null){backAction.run();return;}
    clearNav(p); p.closeContainer();}
  public void open(ServerPlayer p){
    Gui self=this;
    Deque<Gui> stack=NAV.computeIfAbsent(p.getUUID(),k->new ArrayDeque<>());
    boolean fromChat=p.containerMenu==p.inventoryMenu;
    if(fromChat&&!stack.isEmpty()&&stack.peek()!=this)stack.clear();
    if(!stack.isEmpty()&&stack.peek().key.equals(key))stack.pop();
    // Back label names the real parent when history exists.
    if(backLabel!=null&&!stack.isEmpty())
      inv.setItem(45,backItem(stack.peek().label));
    stack.push(this);
    if(stack.size()>12){ // runaway guard: keep newest 12
      Deque<Gui> trimmed=new ArrayDeque<>();
      int i=0; for(Gui g:stack){if(i++<12)trimmed.addLast(g);}
      NAV.put(p.getUUID(),trimmed);}
    sound(p,"click");
    p.openMenu(new MenuProvider(){
      public net.minecraft.network.chat.Component getDisplayName(){return Txt.c(title);}
      public AbstractContainerMenu createMenu(int id,Inventory pinv,Player pl){
        MenuType<?> type=switch(rows){case 1->MenuType.GENERIC_9x1;case 2->MenuType.GENERIC_9x2;
          case 3->MenuType.GENERIC_9x3;case 4->MenuType.GENERIC_9x4;case 5->MenuType.GENERIC_9x5;
          default->MenuType.GENERIC_9x6;};
        ChestMenu chest=new ChestMenu(type,id,pinv,inv,rows){
          @Override public void clicked(int slot,int btn,ContainerInput in,Player pl2){
            if(self.storageSlots>=0&&pl2 instanceof ServerPlayer sp){
              storageClicked(slot,btn,in,sp); return;}
            if(slot>=0&&slot<rows*9&&pl2 instanceof ServerPlayer sp){
              sound(sp,"click");
              if(slot==53&&rows==6){clearNav(sp);sp.closeContainer();return;}
              if(slot==45&&rows==6&&self.backLabel!=null){self.goBack(sp);return;}
              if(self.click!=null)self.click.on(sp,slot,
                in==ContainerInput.QUICK_MOVE,btn==1);}
            // never move items in Lotus GUIs (storage screens excepted)
          }
          void storageClicked(int slot,int btn,ContainerInput in,ServerPlayer sp){
            // Collect/clone can pull locked-row icons: never (Paper rule).
            if(in==ContainerInput.PICKUP_ALL||in==ContainerInput.CLONE)return;
            boolean inTop=slot>=0&&slot<rows*9;
            if(inTop&&slot>=self.storageSlots){
              // Locked row + nav row: no moves of any type; plain
              // left/right clicks run Back / Close / handler.
              // Drag (QUICK_CRAFT) over these slots is dropped, so
              // they never enter the vanilla drag set.
              if(in!=ContainerInput.PICKUP)return;
              sound(sp,"click");
              if(slot==53){clearNav(sp);sp.closeContainer();return;}
              if(slot==45&&self.backLabel!=null){self.goBack(sp);return;}
              if(self.click!=null)self.click.on(sp,slot,false,btn==1);
              return;}
            if(in==ContainerInput.QUICK_MOVE){
              // Manual shift transfer, leftover stays (Paper rule).
              if(slot>=0&&slot<slots.size())quickMoveStack(sp,slot);
              broadcastChanges(); self.storageSave(); return;}
            // Storage + player inventory + outside: vanilla move
            // (pick up, place, swap, number-key, offhand, throw,
            // drag). Blocking the player-inventory half is what
            // made the Paper backpack unusable.
            super.clicked(slot,btn,in,sp);
            self.storageSave();
          }
          @Override public ItemStack quickMoveStack(Player pl2,int i){
            if(self.storageSlots<0||i<0||i>=slots.size())
              return ItemStack.EMPTY;
            Slot from=slots.get(i); ItemStack st=from.getItem();
            if(st.isEmpty())return ItemStack.EMPTY;
            int lo=i<self.storageSlots?rows*9:0;
            int hi=i<self.storageSlots?slots.size():self.storageSlots;
            ItemStack moving=st.copy();
            // Merge similar, then empty slots (same as Paper).
            for(int j=lo;j<hi&&!moving.isEmpty();j++){
              ItemStack cur=slots.get(j).getItem();
              if(cur.isEmpty()||cur.getCount()>=cur.getMaxStackSize())continue;
              if(!ItemStack.isSameItemSameComponents(cur,moving))continue;
              int move=Math.min(cur.getMaxStackSize()-cur.getCount(),
                moving.getCount());
              cur.grow(move); moving.shrink(move); slots.get(j).setChanged();}
            for(int j=lo;j<hi&&!moving.isEmpty();j++){
              if(!slots.get(j).getItem().isEmpty())continue;
              int move=Math.min(moving.getMaxStackSize(),moving.getCount());
              slots.get(j).set(moving.copyWithCount(move));
              moving.shrink(move);}
            from.set(moving.isEmpty()?ItemStack.EMPTY:moving);
            return ItemStack.EMPTY;
          }
          @Override public void removed(Player pl2){
            super.removed(pl2);
            self.storageSave();
            if(self.closeAction!=null)try{self.closeAction.run();}
            catch(Throwable ignored){}}
        };
        self.menu=chest; return chest;}});}
}
