package com.endsight.dungeon;

import java.util.List;
import java.util.Map;

public final class LividChecks {
    private static int checks;
    public static void main(String[] args){
        for(var shade:LividIdentity.Shade.values()){
            yes(LividIdentity.label(shade.title()+" Livid",null)==shade,"named "+shade);
            yes(LividIdentity.label("§"+shade.code+"﴾ Livid ﴿ §c50M❤",null)==shade,"legacy color "+shade);
            yes(LividIdentity.label("﴾ Livid ﴿",shade.rgb)==shade,"component color "+shade);
        }
        for(String falseLabel:List.of("Livid Dagger","[BOSS] Livid: Welcome","[Lvl 100] Livid","Eye of Livid","Livid Fragment","Livid's Friend"))yes(LividIdentity.label(falseLabel,0xFF5555)==null,"false label "+falseLabel);
        yes(LividIdentity.label("Livid",null)==null,"uncolored generic name is unknown");
        var bodies=List.of(new LividIdentity.Body(1,0,70,0,1.8),new LividIdentity.Body(2,4,70,0,1.8));
        yes(LividIdentity.below(0,72.2,0,bodies)==1,"label attaches to body below");
        yes(LividIdentity.below(0,69,0,bodies)==-1,"label below feet rejected");
        yes(LividIdentity.below(0,76,0,bodies)==-1,"unrelated high label rejected");
        yes(LividIdentity.below(2,72,0,bodies)==-1,"remote label rejected");
        yes(LividIdentity.below(.1,72,0,List.of(new LividIdentity.Body(1,0,70,0,1.8),new LividIdentity.Body(2,.2,70,0,1.8)))==-1,"crowded label is ambiguous");
        yes(LividIdentity.selected(LividIdentity.Shade.CROSSED,Map.of(1,LividIdentity.Shade.CROSSED,2,LividIdentity.Shade.HOCKEY))==1,"roof selects matching clone");
        yes(LividIdentity.selected(LividIdentity.Shade.CROSSED,Map.of(1,LividIdentity.Shade.CROSSED,2,LividIdentity.Shade.CROSSED))==-1,"duplicate color is ambiguous");
        yes(LividIdentity.selected(null,Map.of(1,LividIdentity.Shade.HOCKEY))==-1,"missing ceiling is unknown");
        System.out.println(checks+" Livid identity checks passed");
    }
    private static void yes(boolean value,String why){checks++;if(!value)throw new AssertionError(why);}
}
