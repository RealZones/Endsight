package com.endsight.dungeon;

import java.util.List;

public final class DungeonQolChecks {
    private static int checks;
    public static void main(String[] args) {
        var s=new DungeonSessionLogic();
        s.accept("Generating Floor II...",0);s.accept("Dungeon starts in 1 second.",1000);
        yes(s.floor().equals("F2") && s.elapsed(5200)==3,"countdown start");
        s.accept("You are playing as Mage.",2500);yes(s.elapsed(5200)==3,"class line restarted clock");
        result(s,"II",92,"S+",100000);yes(s.totals().runs()==1 && s.totals().average()==92 && !s.running(),"first result");
        result(s,"II",92,"S+",100100);yes(s.totals().runs()==1,"duplicate result");
        result(s,"II",118,"A",120000);yes(s.totals().runs()==2 && s.totals().average()==105,"all grades average");
        yes(s.elapsed(125000)==210,"Time sums completed runs and excludes lobby idle time");
        s.accept("Dungeon starts in 1 second.",125000);
        yes(s.elapsed(131000)==215,"Time adds current run elapsed to completed time");
        s.leave();yes(s.elapsed(140000)==210,"abandoned current run does not inflate completed time");
        s.accept("Generating Floor I...",130000);yes(s.totals().runs()==0,"floor isolation");
        result(s,"I",30,"S",150000);s.accept("Generating Floor II...",160000);
        yes(s.totals().runs()==2 && s.totals().average()==105 && s.elapsed(160000)==210,"return to floor retains its time");
        s.accept("Dungeon Cleared! (01m 20s)",160200);s.accept("Team Score: 300 — S+",160300);
        yes(s.totals().runs()==2,"partial result");
        s.accept("THE CATACOMBS — Floor II",180000);s.accept("Dungeon Cleared! (01m 60s)",180100);s.accept("Team Score: 300 — S+",180200);
        yes(s.totals().runs()==2,"invalid seconds");
        s.accept("THE CATACOMBS — Floor II",190000);s.accept("Dungeon Cleared! (01m 30s)",201000);s.accept("Team Score: 300 — S+",201100);
        yes(s.totals().runs()==2,"stale result");
        s.reset();yes(s.totals().runs()==0,"reset");yes(DungeonSessionLogic.time(105).equals("1:45"),"time format");
        yes(s.elapsed(999999)==0,"reset clears elapsed totals");
        yes(DungeonSessionLogic.time(3661).equals("1:01:01"),"long sessions show hours");
        var screenshot=new DungeonSessionLogic();
        for(int run=0;run<16;run++)result(screenshot,"II",96,"S+",run*100000L);
        screenshot.accept("Generating Floor II...",1600000);screenshot.accept("Dungeon starts in 1 second.",1600000);
        yes(screenshot.totals().runs()==16 && screenshot.totals().average()==96 && screenshot.elapsed(1652000)==1587,"16 runs at 1:36 plus 0:51 is 26:27");
        result(screenshot,"II",96,"S+",1700000);
        yes(screenshot.elapsed(1900000)==1632 && screenshot.totals().runs()==17,"completion adds the run exactly once and stops idle time");
        var xp=new DungeonSessionLogic();long t0=10_000_000;
        xp.accept("Generating Floor II...",t0);xp.accept("Dungeon starts in 1 second.",t0);
        result(xp,"II",99,"S+",t0+100_000);xp.accept("+1,193 Catacombs Experience",t0+100_300);
        yes(xp.xp()==1193,"XP line after a result counts");
        xp.accept("+1,193 Catacombs Experience",t0+100_400);yes(xp.xp()==1193,"second XP line in one block ignored");
        xp.accept("+500 Catacombs Experience",t0+150_000);yes(xp.xp()==1193,"XP line with no result ignored");
        result(xp,"II",99,"S+",t0+200_000);xp.accept("+1,193 Catacombs Experience",t0+200_300);
        yes(xp.xp()==2386 && xp.secondsFor(2386)==199,"rate runs from first start to last gain");
        yes(new DungeonSessionLogic().secondsFor(100)==-1,"no pace before any XP");
        double[] curve={50,125,235};var p0=DungeonSessionLogic.progress(80,curve);
        yes(p0.level()==1 && Math.abs(p0.percent()-40)<1e-9 && p0.remaining()==45,"level and percent");
        yes(DungeonSessionLogic.progress(300,curve).maxed(),"past the curve is max");
        xp.resetTotals();yes(xp.xp()==0 && xp.secondsFor(10)==-1,"reset clears XP");
        var boss=EssenceCosts.read(false,"§aBoss Luck",List.of("Level: 3/4","Cost","100,000 Essence"));
        yes(boss.verified() && boss.remaining()==100000,"recorded Boss Luck");
        var blessing=EssenceCosts.read(true,"Forbidden Blessing",List.of("Level: 0/10","Cost","200 Essence"));
        yes(blessing.verified() && blessing.remaining()==11000,"blessing curve");
        var fairies=EssenceCosts.read(false,"§aHelp of the Fairies",List.of("Start each dungeon with 1 invisible Revive Stone.","Level: 0/1","","Cost: 200,000 Essence","Click to purchase!"));
        yes(fairies!=null && fairies.verified() && fairies.remaining()==200000,"shop name Help of the Fairies");
        yes(!EssenceCosts.read(false,"Boss Luck",List.of("Level: 3/4","10,000 Essence")).verified(),"changed cost");
        yes(!EssenceCosts.read(false,"Boss Luck",List.of("Level: 3/5","100,000 Essence")).verified(),"changed level cap");
        yes(EssenceCosts.read(false,"InfiniLeap",List.of("25,000 Essence"))==null,"utility excluded");
        yes(EssenceCosts.read(true,"Boss Luck",List.of("Level: 3/4","100,000 Essence"))==null,"wrong shop");
        yes(EssenceCosts.read(false,"Boss Luck",List.of("Level: 4/4","MAXED")).remaining()==0,"maxed perk");
        var slow=new BloodFlight(new BloodFlight.Point(0,0,0),0);BloodFlight.Prediction p=null;
        slow.observe(new BloodFlight.Point(0,0,0),1);
        for(int t=1;t<=3;t++)p=slow.observe(new BloodFlight.Point(t*.4,0,0),t+1);
        yes(p!=null && p.ticksLeft()==37 && Math.abs(p.destination().x()-16)<.0001,"slow flight");
        var fast=new BloodFlight(new BloodFlight.Point(0,0,0),0);
        fast.observe(new BloodFlight.Point(0,0,0),1);
        for(int t=1;t<=3;t++)p=fast.observe(new BloodFlight.Point(0,0,t*.6),t+1);
        yes(p!=null && p.ticksLeft()==17 && Math.abs(p.destination().z()-12)<.0001,"fast flight");
        yes(fast.observe(new BloodFlight.Point(2,0,2),5)==null && fast.expired(5),"changed heading");
        var late=new BloodFlight(new BloodFlight.Point(0,0,0),0);yes(late.observe(new BloodFlight.Point(.4,0,0),1)==null,"late discovery");
        var still=new BloodFlight(new BloodFlight.Point(0,0,0),0);
        for(int t=1;t<4;t++)yes(still.observe(new BloodFlight.Point(0,0,0),t)==null,"stationary decoration");
        yes(still.expired(8),"stale entity");
        var unknown=new BloodFlight(new BloodFlight.Point(0,0,0),0);unknown.observe(new BloodFlight.Point(0,0,0),1);
        yes(unknown.observe(new BloodFlight.Point(.2,0,0),2)==null && unknown.expired(2),"unknown speed");
        var skipped=new BloodFlight(new BloodFlight.Point(0,0,0),0);skipped.observe(new BloodFlight.Point(0,0,0),1);
        skipped.observe(new BloodFlight.Point(.6,0,0),2);
        p=skipped.observe(new BloodFlight.Point(1.8,0,0),5);
        yes(p!=null && p.ticksLeft()==17 && Math.abs(p.destination().x()-12)<.0001,"packet gaps preserve the launch point");
        yes(skipped.observe(new BloodFlight.Point(1.8,0,0),6).ticksLeft()==17,"a held server position does not invent travel");
        yes(skipped.expired(10),"a stalled moving head expires");
        var ambiguous=new BloodFlight(new BloodFlight.Point(0,0,0),0);ambiguous.observe(new BloodFlight.Point(0,0,0),1);
        yes(ambiguous.observe(new BloodFlight.Point(1.2,0,0),2)==null,"ambiguous movement step hidden");
        p=ambiguous.observe(new BloodFlight.Point(1.6,0,0),3);
        yes(p!=null && p.ticksLeft()==36,"later step identifies the travel window");
        yes(ambiguous.observe(new BloodFlight.Point(16,0,0),4)==null,"landed flight is hidden");
        System.out.println(checks+" dungeon QoL checks passed");
    }
    private static void result(DungeonSessionLogic s,String floor,int seconds,String grade,long at) {
        s.accept("THE CATACOMBS — Floor "+floor,at);
        s.accept("Dungeon Cleared! ("+String.format("%02dm %02ds",seconds/60,seconds%60)+")",at+100);
        s.accept("Team Score: 300 — "+grade,at+200);
    }
    private static void yes(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
}
