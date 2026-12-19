package app.pocketguide;

import app.pocketguide.Geometry.*;

/** Reads only a user-calibrated spin widget; abstains when the red marker is absent. */
public final class SpinReader {
    public static Spin read(int[] argb,int width,int height,Table widget) {
        if(widget==null || widget.width()<4 || widget.height()<4)return null;
        double cx=(widget.left()+widget.right())/2,cy=(widget.top()+widget.bottom())/2;
        double rx=widget.width()/2,ry=widget.height()/2,sx=0,sy=0,total=0;
        int count=0;
        for(int y=Math.max(0,(int)widget.top());y<Math.min(height,widget.bottom());y++)
            for(int x=Math.max(0,(int)widget.left());x<Math.min(width,widget.right());x++){
                if(Math.pow((x-cx)/rx,2)+Math.pow((y-cy)/ry,2)>.9)continue;
                int c=argb[y*width+x],r=(c>>16)&255,g=(c>>8)&255,b=c&255;
                if(r>130 && r>g*1.45 && r>b*1.35){double weight=r-Math.max(g,b);sx+=x*weight;sy+=y*weight;total+=weight;count++;}
            }
        if(count<2 || count>widget.width()*widget.height()*.2)return null;
        double side=(sx/total-cx)/(rx*.8),follow=(cy-sy/total)/(ry*.8);
        return new Spin(Math.abs(side)<.08?0:side,Math.abs(follow)<.08?0:follow);
    }
}
