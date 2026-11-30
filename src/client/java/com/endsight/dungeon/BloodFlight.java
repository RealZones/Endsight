package com.endsight.dungeon;

/** Fits a straight flight to server movement steps after seeing the head at rest. */
public final class BloodFlight {
    public record Point(double x, double y, double z) {
        double distance(Point other) { double a=x-other.x,b=y-other.y,c=z-other.z; return Math.sqrt(a*a+b*b+c*c); }
    }
    public record Prediction(Point destination, int ticksLeft) { }
    private final Point origin;
    private Point last;
    private int seenAt, movedAt, beganAt=-1;
    private boolean resting, rejected, slow=true, fast=true;
    private Prediction prediction;

    public BloodFlight(Point first, int tick) { origin=first;last=first;seenAt=tick; }

    public Prediction observe(Point point, int tick) {
        if (rejected || tick<=seenAt) return null;
        if (tick-seenAt>4) {rejected=true;return null;}
        seenAt=tick;
        if (point.distance(last)<.003) {
            if (beganAt<0) resting=true;
            return beganAt>=0 && tick-movedAt<=3 ? prediction : null;
        }
        // A head first seen in motion has an unknown launch point. Guessing its
        // remaining distance would give a convincing timer at the wrong location.
        if (!resting) {rejected=true;return null;}
        double distance=origin.distance(point);
        if (beganAt<0) beganAt=tick;
        if (distance<.35) {rejected=true;return null;}
        if (origin.distance(last)>.003) {
            Point end=last;
            double ex=end.x-origin.x,ey=end.y-origin.y,ez=end.z-origin.z;
            double px=point.x-origin.x,py=point.y-origin.y,pz=point.z-origin.z;
            double dot=(ex*px+ey*py+ez*pz)/(ex*ex+ey*ey+ez*ez);
            double ax=px-dot*ex,ay=py-dot*ey,az=pz-dot*ez;
            if (dot<0 || ax*ax+ay*ay+az*az>.0036 || distance+.01<origin.distance(last)) {rejected=true;return null;}
        }
        slow &= fits(distance,.4,40);
        fast &= fits(distance,.6,20);
        last=point;movedAt=tick;
        if (slow==fast) {prediction=null;if(!slow)rejected=true;return null;}
        double step=slow?.4:.6;
        int count=slow?40:20, used=(int)Math.round(distance/step), left=count-used;
        if (left<=0) {rejected=true;prediction=null;return null;}
        double remaining=left*step/distance;
        prediction=new Prediction(new Point(point.x+(point.x-origin.x)*remaining,
                point.y+(point.y-origin.y)*remaining,point.z+(point.z-origin.z)*remaining),left);
        return prediction;
    }
    private static boolean fits(double distance,double step,int total) {
        long n=Math.round(distance/step);
        return n>=1 && n<total && Math.abs(distance-n*step)<.015;
    }
    public boolean expired(int tick) {
        return rejected || tick-seenAt>4 || beganAt>=0 && (tick-movedAt>4 || tick-beganAt>45);
    }
}
