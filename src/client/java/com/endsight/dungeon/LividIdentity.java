package com.endsight.dungeon;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/** Clone names and the ceiling's Minecraft dye colors describe the same nine identities. */
public final class LividIdentity {
    public enum Shade {
        VENDETTA('f',0xFFFFFF), CROSSED('d',0xFF55FF), HOCKEY('c',0xFF5555),
        DOCTOR('7',0xAAAAAA), FROG('2',0x00AA00), SMILE('a',0x55FF55),
        SCREAM('9',0x5555FF), PURPLE('5',0xAA00AA), ARCADE('e',0xFFFF55);
        public final char code;
        public final int rgb;
        Shade(char code,int rgb){this.code=code;this.rgb=rgb;}
        public String title(){String name=name().toLowerCase(Locale.ROOT);return Character.toUpperCase(name.charAt(0))+name.substring(1);}
    }
    private static final Pattern FORMAT=Pattern.compile("§.");
    private static final Pattern LABEL=Pattern.compile("^[﴾\\s]*(?:(vendetta|crossed|hockey|doctor|frog|smile|scream|purple|arcade)\\s+)?livid[\\s﴿0-9.,/kmb❤♥hp%+−-]*$",Pattern.CASE_INSENSITIVE);
    private LividIdentity(){ }
    public static Shade rgb(int rgb){for(Shade s:Shade.values())if(s.rgb==(rgb&0xFFFFFF))return s;return null;}
    public static Shade label(String raw,Integer color){
        if(raw==null)return null;
        var match=LABEL.matcher(FORMAT.matcher(raw).replaceAll("").strip());
        if(!match.matches())return null;
        if(match.group(1)!=null)return Shade.valueOf(match.group(1).toUpperCase(Locale.ROOT));
        Shade legacy=null;
        int end=raw.toLowerCase(Locale.ROOT).indexOf("livid");
        for(int i=0;i+1<end;i++)if(raw.charAt(i)=='§'){
            char code=Character.toLowerCase(raw.charAt(++i));
            for(Shade s:Shade.values())if(s.code==code)legacy=s;
        }
        return legacy!=null?legacy:color==null?null:rgb(color);
    }
    public record Body(int id,double x,double y,double z,double height){ }
    /** A label must have one clearly closest body below it; a crowd is ambiguous. */
    public static int below(double x,double y,double z,List<Body> bodies){
        int selected=-1;double best=Double.POSITIVE_INFINITY,next=Double.POSITIVE_INFINITY;
        for(Body body:bodies){
            double dx=x-body.x,dz=z-body.z,dy=y-body.y;
            if(dx*dx+dz*dz>2.25 || dy<0 || dy>4)continue;
            double head=dy-body.height-.2,score=dx*dx+dz*dz+head*head*.3;
            if(score<best){next=best;best=score;selected=body.id;}else next=Math.min(next,score);
        }
        return next-best>.15?selected:-1;
    }
    public static int selected(Shade ceiling,Map<Integer,Shade> bodies){
        if(ceiling==null)return -1;
        int found=-1;
        for(var entry:bodies.entrySet())if(entry.getValue()==ceiling){if(found!=-1)return -1;found=entry.getKey();}
        return found;
    }
}
