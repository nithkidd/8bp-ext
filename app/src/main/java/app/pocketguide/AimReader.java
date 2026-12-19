package app.pocketguide;

import app.pocketguide.Geometry.*;
import java.util.List;

/** Reads a visible neutral aiming line or a warm-colored cue shaft. Abstains on weak evidence. */
public final class AimReader {
    public record Reading(V direction,double confidence) {}
    public static Reading read(int[] pixels,int w,int h,Table table,Ball cue,List<Ball> balls){
        if(table==null||cue==null)return null;
        boolean[] white=new boolean[w*h],wood=new boolean[w*h];
        for(int i=0;i<pixels.length;i++){
            int c=pixels[i],r=(c>>16)&255,g=(c>>8)&255,b=c&255;
            white[i]=Math.min(r,Math.min(g,b))>185&&Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))<68;
            wood[i]=r>100&&r>g*1.08&&g>b*1.12;
        }
        double best=0,second=0,bestAngle=0;boolean backwards=false;
        double[] scores=new double[720];boolean[] reversed=new boolean[720];
        for(int a=0;a<720;a++){
            double angle=a*Math.PI/360,dx=Math.cos(angle),dy=Math.sin(angle);
            double forward=score(white,w,h,table,cue,balls,dx,dy,true),shaft=score(wood,w,h,table,cue,balls,dx,dy,false)*.72;
            scores[a]=Math.max(forward,shaft);reversed[a]=shaft>forward;
            if(scores[a]>best){best=scores[a];bestAngle=angle;backwards=reversed[a];}
        }
        int winner=(int)Math.round(bestAngle*360/Math.PI)%720;
        for(int a=0;a<720;a++){int diff=Math.abs(a-winner);diff=Math.min(diff,720-diff);if(diff>24)second=Math.max(second,scores[a]);}
        if(best<Math.max(12,cue.radius()*3.5)||best<second*1.12)return null;
        V direction=new V(Math.cos(bestAngle),Math.sin(bestAngle));if(backwards)direction=direction.mul(-1);
        return new Reading(direction,Math.min(.98,.55+(best-second)/Math.max(1,best)*.45));
    }
    static double score(boolean[] mask,int w,int h,Table table,Ball cue,List<Ball> balls,double dx,double dy,boolean forward){
        double count=0,gap=0;boolean began=false;double start=cue.radius()*1.5,max=forward?Math.min(table.width()*.7,260):cue.radius()*16;
        for(double d=start;d<max;d+=1.5){
            double px=cue.center().x()+dx*d,py=cue.center().y()+dy*d;
            if(px<1||py<1||px>=w-1||py>=h-1)break;
            if(forward&&!table.contains(new V(px,py)))break;
            boolean hit=false;
            for(int offset=-1;offset<=1;offset++){
                int x=(int)Math.round(px-dy*offset),y=(int)Math.round(py+dx*offset);
                if(x>=0&&y>=0&&x<w&&y<h&&mask[y*w+x])hit=true;
            }
            if(hit){began=true;count+=1.5;gap=0;}else gap+=1.5;
            if(!began&&d>cue.radius()*4)break;
            if(began&&gap>Math.max(7,cue.radius()*1.4))break;
        }
        return count;
    }
}
