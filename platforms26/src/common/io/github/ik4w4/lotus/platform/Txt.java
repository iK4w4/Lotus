package io.github.ik4w4.lotus.platform;
import net.minecraft.network.chat.*;
import java.util.*;
/** '&' colour codes + &#RRGGBB -> Component. Same syntax as Paper config. */
public final class Txt {
  private Txt(){}
  static final Map<Character,Integer> C=new HashMap<>();
  static{String h="0123456789abcdef";int[]v={0,0xAA,0xAA00,0xAAAA,0xAA0000,0xAA00AA,0xFFAA00,0xAAAAAA,0x555555,0x5555FF,0x55FF55,0x55FFFF,0xFF5555,0xFF55FF,0xFFFF55,0xFFFFFF};
    for(int i=0;i<16;i++)C.put(h.charAt(i),v[i]);}
  public static MutableComponent c(String s){
    if(s==null)s=""; MutableComponent out=Component.empty(); StringBuilder b=new StringBuilder();
    Style st=Style.EMPTY.withItalic(false);
    for(int i=0;i<s.length();i++){char ch=s.charAt(i);
      if(ch=='&'&&i+1<s.length()){char n=Character.toLowerCase(s.charAt(i+1));
        if(n=='#'&&i+7<s.length()){try{int rgb=Integer.parseInt(s.substring(i+2,i+8),16);
          flush(out,b,st); st=st.withColor(rgb); i+=7; continue;}catch(Exception e){}}
        if(C.containsKey(n)){flush(out,b,st); st=Style.EMPTY.withItalic(false).withColor(C.get(n)); i++; continue;}
        if("klmno".indexOf(n)>=0){flush(out,b,st);
          st=switch(n){case 'k'->st.withObfuscated(true);case 'l'->st.withBold(true);
            case 'm'->st.withStrikethrough(true);case 'n'->st.withUnderlined(true);default->st.withItalic(true);};
          i++; continue;}
        if(n=='r'){flush(out,b,st); st=Style.EMPTY.withItalic(false); i++; continue;}}
      b.append(ch);}
    flush(out,b,st); return out;}
  static void flush(MutableComponent o,StringBuilder b,Style st){
    if(b.length()>0){o.append(Component.literal(b.toString()).withStyle(st)); b.setLength(0);}}
  public static String strip(String s){return s==null?"":s.replaceAll("&(#[0-9a-fA-F]{6}|.)","");}
}
