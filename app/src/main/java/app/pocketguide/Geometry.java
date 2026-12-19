package app.pocketguide;

import java.util.ArrayList;
import java.util.List;

/** Equal-mass geometry in display pixels, with an approximate spin response. No speed or throw model. */
public final class Geometry {
    public record V(double x, double y) {
        public V add(V b) { return new V(x+b.x, y+b.y); }
        public V sub(V b) { return new V(x-b.x, y-b.y); }
        public V mul(double k) { return new V(x*k, y*k); }
        public double dot(V b) { return x*b.x+y*b.y; }
        public double length() { return Math.hypot(x,y); }
        public V unit() { double n=length(); return n<1e-8 ? new V(0,0) : mul(1/n); }
    }
    public record Table(double left, double top, double right, double bottom) {
        public double width() { return right-left; }
        public double height() { return bottom-top; }
        public boolean contains(V p) { return p.x>=left && p.x<=right && p.y>=top && p.y<=bottom; }
    }
    public record Ball(V center, double radius, String label, int color, double confidence,BallIdentity identity) {
        public Ball(V center,double radius,String label,int color,double confidence){this(center,radius,label,color,confidence,BallIdentity.unknown(label));}
    }
    public record Segment(V from, V to, int kind) {} // 0 cue, 1 object, 2 tangent
    public record Prediction(List<Segment> segments, V contact, boolean pocketed) {}
    /** Normalized tip offset. Positive y is follow (top spin), positive x is right spin. */
    public record Spin(double side,double follow) {
        public static final Spin NONE=new Spin(0,0);
        public Spin { side=Math.max(-1,Math.min(1,side));follow=Math.max(-1,Math.min(1,follow)); }
    }

    public static double circleHit(V origin, V direction, V center, double radius) {
        V delta=origin.sub(center);
        double b=delta.dot(direction), c=delta.dot(delta)-radius*radius;
        // Touching/overlapping balls collide immediately only while approaching.
        if(c<=1e-6 && b< -1e-8)return 0;
        double discriminant=b*b-c;
        if(discriminant<0) return Double.POSITIVE_INFINITY;
        double t=-b-Math.sqrt(discriminant);
        return t>0.01 ? t : Double.POSITIVE_INFINITY;
    }

    public static Prediction predict(Table table, Ball cue, V aim, List<Ball> objects, int banks) {
        return predict(table,cue,aim,objects,banks,Spin.NONE);
    }
    public static Prediction predict(Table table, Ball cue, V aim, List<Ball> objects, int banks,Spin spin) {
        List<Segment> lines=new ArrayList<>();
        V direction=aim.sub(cue.center).unit();
        if(direction.length()<0.5 || !table.contains(cue.center)) return new Prediction(lines,null,false);
        return trace(table,cue.center,direction,cue.radius,objects,banks,0,lines,true,spin);
    }

    private static Prediction trace(Table t,V start,V d,double radius,List<Ball> balls,int banks,
                                    int kind,List<Segment> lines,boolean branch,Spin spin) {
        V p=start;
        double l=t.left+radius,r=t.right-radius,top=t.top+radius,b=t.bottom-radius;
        if(l>=r || top>=b) return new Prediction(lines,null,false);
        for(int i=0;i<=banks;i++) {
            double tx=d.x>1e-8?(r-p.x)/d.x:d.x< -1e-8?(l-p.x)/d.x:Double.POSITIVE_INFINITY;
            double ty=d.y>1e-8?(b-p.y)/d.y:d.y< -1e-8?(top-p.y)/d.y:Double.POSITIVE_INFINITY;
            double wall=Math.min(tx,ty);
            if(!Double.isFinite(wall) || wall<0) break;
            double nearest=wall;
            Ball hit=null;
            for(Ball ball:balls) {
                double distance=circleHit(p,d,ball.center,radius+ball.radius);
                if(distance<nearest) { nearest=distance; hit=ball; }
            }
            V end=p.add(d.mul(nearest));
            lines.add(new Segment(p,end,kind));
            if(hit!=null) {
                if(branch) {
                    V normal=hit.center.sub(end).unit();
                    // Approximation: spin-dependent follow/draw adds a normal component after impact.
                    V tangent=d.sub(normal.mul(d.dot(normal))).add(normal.mul(spin.follow*.65*Math.max(0,d.dot(normal))));
                    List<Ball> remaining=new ArrayList<>(balls); remaining.remove(hit);
                    trace(t,hit.center,normal,hit.radius,remaining,Math.min(2,banks),1,lines,false,Spin.NONE);
                    if(tangent.length()>0.05)
                        trace(t,end,tangent.unit(),radius,remaining,1,2,lines,false,spin);
                }
                return new Prediction(lines,end,false);
            }
            // Six pocket openings; stop the center path at a mouth rather than reflect it.
            double mouth=radius*2.5;
            boolean vertical=tx<=ty+1e-6,horizontal=ty<=tx+1e-6;
            boolean corner=(Math.min(Math.abs(end.x-l),Math.abs(end.x-r))<mouth &&
                    Math.min(Math.abs(end.y-top),Math.abs(end.y-b))<mouth);
            boolean middle=horizontal && Math.abs(end.x-(l+r)/2)<mouth;
            if(corner || middle) return new Prediction(lines,null,true);
            d=new V(vertical?-d.x:d.x,horizontal?-d.y:d.y);
            // Empirical side-spin cushion adjustment; deliberately bounded and marked approximate.
            if(spin.side!=0) {
                V along=vertical?new V(0,Math.signum(d.x)):new V(-Math.signum(d.y),0);
                d=d.add(along.mul(spin.side*.28)).unit();
            }
            p=end;
        }
        return new Prediction(lines,null,false);
    }
}
