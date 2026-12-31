package io.github.ik4w4.lotus.skills;
import org.bukkit.Material;
/** The 7 always-active skills. Icons/effects exist in 1.16.5 (both tiers). */
public enum Skill {
    MINING("Mining","&b",Material.DIAMOND_PICKAXE,"FAST_DIGGING"),
    FARMING("Farming","&a",Material.WHEAT,"REGENERATION"),
    COMBAT("Combat","&c",Material.DIAMOND_SWORD,"INCREASE_DAMAGE"),
    FORAGING("Foraging","&2",Material.OAK_LOG,"SPEED"),
    FISHING("Fishing","&3",Material.FISHING_ROD,"WATER_BREATHING"),
    ENCHANTING("Enchanting","&d",Material.ENCHANTING_TABLE,"NIGHT_VISION"),
    BUILDING("Building","&e",Material.BRICKS,"DAMAGE_RESISTANCE");
    public final String display,color,effectName; public final Material icon;
    Skill(String d,String c,Material i,String e){display=d;color=c;icon=i;effectName=e;}
    public String key(){return name().toLowerCase();}
    public static Skill byKey(String k){for(Skill s:values())if(s.key().equalsIgnoreCase(k))return s;return null;}
}
