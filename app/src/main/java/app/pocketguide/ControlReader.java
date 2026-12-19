package app.pocketguide;

import app.pocketguide.Geometry.*;

/** Screen-only readers for a white/red spin pad and a left-side cue pull control. */
public final class ControlReader {
    public record SpinReading(Spin spin,Table bounds) {}
    public static SpinReading spin(int[] p,int w,int h,Table table,Table calibrated){
        if(calibrated!=null){Spin value=SpinReader.read(p,w,h,calibrated);return value==null?null:new SpinReading(value,calibrated);}
        if(table==null)return null;
        boolean[] white=new boolean[w*h];
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){
            int c=p[y*w+x],r=(c>>16)&255,g=(c>>8)&255,b=c&255;
            white[y*w+x]=Math.min(r,Math.min(g,b))>120&&Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))<65;
        }
        int[] queue=new int[w*h];SpinReading best=null;double bestScore=0;
        for(int seed=0;seed<white.length;seed++)if(white[seed]){
            int head=0,tail=0,left=w,right=0,top=h,bottom=0;queue[tail++]=seed;white[seed]=false;
            while(head<tail){int i=queue[head++],x=i%w,y=i/w;left=Math.min(left,x);right=Math.max(right,x);top=Math.min(top,y);bottom=Math.max(bottom,y);
                if(x>0&&white[i-1]){white[i-1]=false;queue[tail++]=i-1;}if(x<w-1&&white[i+1]){white[i+1]=false;queue[tail++]=i+1;}
                if(y>0&&white[i-w]){white[i-w]=false;queue[tail++]=i-w;}if(y<h-1&&white[i+w]){white[i+w]=false;queue[tail++]=i+w;}
            }
            int bw=right-left+1,bh=bottom-top+1;double diameter=Math.max(bw,bh);
            if(diameter<12||diameter>Math.min(w*.65,h*.85)||Math.min(bw,bh)<diameter*.55||tail<diameter*diameter*.38)continue;
            if(diameter<h*.35&&right<w*.94)continue;
            if(left<table.right()&&top>table.top()&&bottom<table.bottom()&&diameter<h*.35)continue;
            double cx=(left+right)/2.0,cy=(top+bottom)/2.0,r=diameter/2;
            if(right==w-1)cx=left+r;if(left==0)cx=right-r;if(top==0)cy=bottom-r;
            Table bounds=new Table(cx-r,cy-r,cx+r,cy+r);Spin value=SpinReader.read(p,w,h,bounds);
            if(value!=null){double score=tail/(diameter*diameter);if(score>bestScore){bestScore=score;best=new SpinReading(value,bounds);}}
        }
        return best;
    }
    /** Reads the neutral cap of the cue inside the left power rail; falls back to a horizontal handle. */
    public static Double power(int[] p,int w,int h,Table table){
        if(table==null||table.left()<25)return null;
        Double rail=railPower(p,w,h,table);if(rail!=null)return rail;
        int x0=Math.max(1,(int)(table.left()*.25)),x1=Math.min(w-1,(int)table.left()-3);
        double neutral=(table.top()+table.bottom())*.5,span=table.height()*.38;
        int best=0,bestY=0;
        for(int y=Math.max(1,(int)neutral-5);y<Math.min(h-1,neutral+span);y++){
            int count=0;
            for(int x=x0;x<x1;x++){
                int c=p[y*w+x],r=(c>>16)&255,g=(c>>8)&255,b=c&255;
                if(Math.max(r,Math.max(g,b))>155&&(Math.min(r,Math.min(g,b))>85||(r>110&&g>85&&b<g)))count++;
            }
            if(count>best){best=count;bestY=y;}
        }
        if(best<(x1-x0)*.5||x1-x0<15)return null;
        return Math.max(0,Math.min(1,(bestY-neutral)/span));
    }
    static Double railPower(int[] p,int w,int h,Table table){
        int railTop=0,railBottom=0,best=0;
        int xmax=Math.min(w-1,Math.max(4,(int)(table.left()*.27)));
        for(int x=1;x<xmax;x++){
            int start=-1,gap=0;
            for(int y=Math.max(0,(int)table.top());y<Math.min(h,(int)table.bottom());y++){
                int c=p[y*w+x],r=(c>>16)&255,g=(c>>8)&255,b=c&255;
                boolean warm=r>110&&r>b*1.2&&g>8;
                if(warm){if(start<0)start=y;gap=0;}else gap++;
                if(start>=0&&(gap>4||y==(int)table.bottom()-1)){
                    int end=y-gap;if(end-start>best){best=end-start;railTop=start;railBottom=end;}start=-1;gap=0;
                }
            }
        }
        if(best<table.height()*.45)return null;
        railTop=Math.min(railTop,(int)Math.round(table.top()+table.height()*.14));
        railBottom=Math.max(railBottom,(int)Math.round(table.bottom()-table.height()*.14));
        int marker=-1,bestWhite=0;
        for(int y=railTop+5;y<railBottom-4;y++){
            int count=0;
            for(int x=1;x<xmax;x++){int c=p[y*w+x],r=(c>>16)&255,g=(c>>8)&255,b=c&255;if(Math.min(r,Math.min(g,b))>175&&Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b))<60)count++;}
            if(count>=2&&count>=bestWhite){bestWhite=count;marker=y;}
        }
        if(marker<0)return null;
        return Math.max(0,Math.min(1,(marker-(railTop+7.0))/Math.max(1,railBottom-railTop-14.0)));
    }

}
