package io.github.ik4w4.lotus.skills;
/**
 * Skill curve, cap 60 default. Raw shapes are config coefficients, then
 * NORMALISED to exact config targets so totals are exact by construction:
 *  cumXp(l) = round((a*x + b*x^2) * targetCum / raw(max))   x = l-1
 *  prize(l) = round(base*growth^(l-2) * targetPrize/rawSum), rounding
 *             remainder corrected on the last level.
 *  levelXp(l) likewise normalised to its exact lifetime target.
 * Defaults reproduce the reference design totals: cum60=54,442,
 * lifetime prize=119,504/skill, lifetime level XP=11,037/skill.
 * Pure logic, no Bukkit: unit-tested.
 */
public final class SkillCurve {
    private final int maxLevel; private final long[] cum,prize,levelXp;
    public SkillCurve(int maxLevel,double cumA,double cumB,long targetCum,
                      double prizeBase,double prizeGrowth,long targetPrize,
                      double lxBase,double lxLin,double lxQuad,long targetLevelXp){
        maxLevel=Math.max(2,maxLevel);
        this.maxLevel=maxLevel; cum=new long[maxLevel+1]; prize=new long[maxLevel+1]; levelXp=new long[maxLevel+1];
        double rawMax=cumA*(maxLevel-1)+cumB*(maxLevel-1)*(maxLevel-1);
        double cumScale=rawMax<=0?0:(double)targetCum/rawMax;
        for(int l=2;l<=maxLevel;l++){double x=l-1;cum[l]=Math.round((cumA*x+cumB*x*x)*cumScale);}
        cum[maxLevel]=targetCum;
        double pSum=0,lSum=0;
        for(int l=2;l<=maxLevel;l++){pSum+=prizeBase*Math.pow(prizeGrowth,l-2);
            double x=l-2;lSum+=lxBase+lxLin*x+lxQuad*x*x;}
        double pScale=pSum<=0?0:(double)targetPrize/pSum;
        double lScale=lSum<=0?0:(double)targetLevelXp/lSum;
        long pAcc=0,lAcc=0;
        for(int l=2;l<=maxLevel;l++){
            prize[l]=Math.round(prizeBase*Math.pow(prizeGrowth,l-2)*pScale);pAcc+=prize[l];
            double x=l-2;levelXp[l]=Math.round((lxBase+lxLin*x+lxQuad*x*x)*lScale);lAcc+=levelXp[l];}
        prize[maxLevel]+=targetPrize-pAcc; levelXp[maxLevel]+=targetLevelXp-lAcc;
    }
    public int getMaxLevel(){return maxLevel;}
    public long cumXp(int level){return level<=1?0:cum[Math.min(level,maxLevel)];}
    public long prizeCoins(int level){return level<2||level>maxLevel?0:prize[level];}
    public long levelXpReward(int level){return level<2||level>maxLevel?0:levelXp[level];}
    public int levelForXp(long xp){int l=1;while(l<maxLevel&&xp>=cum[l+1])l++;return l;}
    public long xpIntoLevel(long xp){int l=levelForXp(xp);return xp-cumXp(l);}
    public long xpNeededForNext(long xp){int l=levelForXp(xp);
        return l>=maxLevel?0:cumXp(l+1)-cumXp(l);}
    /** True at/above the cap: progress is complete, never 0/MAX. */
    public boolean isMaxLevel(long xp){return levelForXp(xp)>=maxLevel;}
    /** Progress fraction 0..1; exactly 1.0 at/above the cap. */
    public double progressFraction(long xp){
        if(isMaxLevel(xp))return 1.0;
        long need=xpNeededForNext(xp);
        if(need<=0)return 1.0;
        double f=(double)xpIntoLevel(xp)/need;
        return f<0?0:f>1?1:f;}
    /** Progress percent 0..100; 100 at/above the cap. */
    public int progressPercent(long xp){
        return (int)Math.round(progressFraction(xp)*100);}
    /**
     * Lore progress label: the MAX label alone at/above the cap
     * (full bar + MAX), else "into/needed" from the caller's
     * already-formatted numbers.
     */
    public String progressLabel(long xp,String maxLabel,
                                String intoLabel,String neededLabel){
        return isMaxLevel(xp)?maxLabel:intoLabel+"/"+neededLabel;}
    public long lifetimePrize(){long s=0;for(int l=2;l<=maxLevel;l++)s+=prize[l];return s;}
    public long lifetimeLevelXp(){long s=0;for(int l=2;l<=maxLevel;l++)s+=levelXp[l];return s;}
    /** Roadmap page (0-based) containing a level; pages of 21: 2-22,23-43,44-60. */
    public static int roadmapPageForLevel(int level){return Math.max(0,(Math.max(2,level)-2)/21);}
    public static int roadmapPages(int maxLevel){return (maxLevel-2)/21+1;}
    /** Magnet radius for total skill level; tiers 25/75/150/300 -> 3/5/7/10. */
    public static int magnetRadius(int total,int[] thresholds,int[] radii){
        if(thresholds==null||radii==null)return 0;
        int r=0,n=Math.min(thresholds.length,radii.length);
        for(int i=0;i<n;i++)if(total>=thresholds[i])r=radii[i];return r;}
    /** Quest rotation index for an epoch day. */
    public static int rotationIndex(long epochDay,int size){
        return size<=0?0:(int)Math.floorMod(epochDay,(long)size);}
}
