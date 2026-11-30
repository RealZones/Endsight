package com.endsight.dungeon;

import java.util.Map;
import java.util.regex.Pattern;

/** Question families supplement exact wording; learned rulings still have priority. */
final class QuizAnswers {
    private static final Pattern WORDS=Pattern.compile("[^a-z0-9]+"),SPACE=Pattern.compile("\\s+");
    private static final Map<String,String> STATUS=Map.of(
            "watcher","Stalker","bonzo","New Necromancer","scarf","Apprentice Necromancer",
            "professor","Professor","thorn","Shaman Necromancer","livid","Master Necromancer","sadan","Necromancer Lord");
    private static final String OUTSIDERS="Cave Spider|Dashing Spooder|Wither Skeleton|Broodfather|Night Spider|Zombie Spider|Flame Spider|Lonely Spider|Crypt Lurker";
    private static final String DRAGONS="Booger|Booger Dragon|Elder|Elder Dragon|Holy|Holy Dragon|Professor|Professor Dragon|Stable|Stable Dragon|Stonk|Stonk Dragon|Weak|Weak Dragon|Zoomer|Zoomer Dragon";
    private QuizAnswers(){ }

    static String candidates(String question){
        String q=" "+SPACE.matcher(WORDS.matcher(QuizLogic.normalize(question)).replaceAll(" ")).replaceAll(" ").strip()+" ";
        if(has(q,"fairy soul") || has(q,"fairy souls")){
            if(has(q,"total"))return count(289,"Fairy Souls");
            if(has(q,"backwater"))return count(5,"Fairy Souls");
            if(has(q,"farming"))return count(20,"Fairy Souls");
            if(has(q,"spider") || has(q,"spiders"))return count(19,"Fairy Souls");
            if(has(q,"dungeon") && has(q,"hub"))return count(7,"Fairy Souls");
            if(has(q,"gold") && has(q,"mine"))return count(12,"Fairy Souls");
            if(has(q,"crimson") || has(q,"isle") && !has(q,"end"))return count(29,"Fairy Souls");
            if(has(q,"deep") || has(q,"cavern") || has(q,"caverns"))return count(21,"Fairy Souls");
            if(has(q,"jerry"))return count(5,"Fairy Souls");
            if(has(q,"park"))return count(12,"Fairy Souls");
            if(has(q,"end"))return count(12,"Fairy Souls");
            if(has(q,"hub"))return count(80,"Fairy Souls");
            return null;
        }
        if(has(q,"status of")){
            if(has(q,"maxor") && has(q,"storm") && has(q,"goldor") && has(q,"necron"))return "The Wither Lords|Wither Lords";
            String answer=null;
            for(var status:STATUS.entrySet())if(has(q,status.getKey())){if(answer!=null)return null;answer=status.getValue();}
            return answer;
        }
        if(has(q,"does not spawn in") && (has(q,"spider") || has(q,"spiders")))return OUTSIDERS;
        if(has(q,"only") && (has(q,"spawn") || has(q,"spawns")) && has(q,"night"))return "Ghast|Zombie Villager";
        if(has(q,"not") && has(q,"dragon"))return DRAGONS;
        if(has(q,"rick s brother") || has(q,"ricks brother"))return "Pat";
        if(has(q,"which brother") || has(q,"brother is on") || has(q,"brother is in"))return "Rick";
        if(has(q,"vendor") && has(q,"stained"))return "Wool Weaver";
        if((has(q,"pets") || has(q,"pet")) && (has(q,"upgrade") || has(q,"upgrades")))return "Kat";
        if(has(q,"lady") && has(q,"nether"))return "Elle";
        if(has(q,"rogue sword"))return "Jamie";
        if((has(q,"unique") && has(q,"minion")) || has(q,"minions are there") || has(q,"unique minions"))return count(61,"Minions");
        return null;
    }
    private static String count(int n,String unit){return n+"|"+n+" "+unit;}
    private static boolean has(String text,String words){return text.contains(" "+words+" ");}
}
