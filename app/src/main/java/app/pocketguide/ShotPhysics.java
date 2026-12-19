package app.pocketguide;

import java.util.*;
import app.pocketguide.Geometry.*;

/** Bounded equal-mass simulation. Distances are estimates, not game-engine values. */
public final class ShotPhysics {
    public record Model(double maxSpeed,double friction,double cushion) {
        public Model {
            if(!Double.isFinite(maxSpeed)||!Double.isFinite(friction)||!Double.isFinite(cushion)||maxSpeed<=0||friction<=0)throw new IllegalArgumentException("Invalid motion model");
            cushion=Math.max(.1,Math.min(1,cushion));
        }
        public static Model estimated(Table table){return new Model(table.width()*1.7,table.width()*.42,.82);}
    }
    public record Trail(Ball ball,List<V> points,V stop,boolean pocketed) {}
    public record Result(List<Trail> trails,boolean truncated) {
        public static final Result EMPTY=new Result(List.of(),false);
    }
    public static Result shot(Table table,Ball cue,V direction,List<Ball> objects,double power,Spin spin,Model model){
        if(!Double.isFinite(power)||power<=0||direction==null||direction.length()<.5)return Result.EMPTY;
        List<Ball> all=new ArrayList<>();all.add(cue);all.addAll(objects);
        List<V> velocities=new ArrayList<>();velocities.add(direction.unit().mul(model.maxSpeed()*Math.pow(Math.min(1,power),.75)));
        for(int i=1;i<all.size();i++)velocities.add(new V(0,0));
        return simulate(table,all,velocities,0,spin,model);
    }
    public static Result simulate(Table table,List<Ball> balls,List<V> velocities,int cueIndex,Spin spin,Model model){
        if(balls.size()>16||balls.size()!=velocities.size())throw new IllegalArgumentException("Invalid ball state");
        int n=balls.size();V[] p=new V[n],v=new V[n];boolean[] active=new boolean[n],moved=new boolean[n],potted=new boolean[n];
        List<List<V>> paths=new ArrayList<>();double minRadius=Double.POSITIVE_INFINITY;
        for(int i=0;i<n;i++){
            Ball b=balls.get(i);V velocity=velocities.get(i);
            if(b.radius()<=0||!Double.isFinite(b.radius())||!Double.isFinite(velocity.x())||!Double.isFinite(velocity.y()))throw new IllegalArgumentException("Invalid ball values");
            p[i]=new V(Math.max(table.left()+b.radius(),Math.min(table.right()-b.radius(),b.center().x())),Math.max(table.top()+b.radius(),Math.min(table.bottom()-b.radius(),b.center().y())));
            v[i]=velocity;active[i]=table.width()>2*b.radius()&&table.height()>2*b.radius();paths.add(new ArrayList<>(List.of(p[i])));minRadius=Math.min(minRadius,b.radius());
        }
        boolean cueContact=false,truncated=true;double elapsed=0;
        for(int step=0;step<6000 && elapsed<8;step++){
            double fastest=0;for(int i=0;i<n;i++)if(active[i])fastest=Math.max(fastest,v[i].length());
            if(fastest<model.friction()*.012){truncated=false;break;}
            double dt=Math.min(1.0/180,minRadius*.3/Math.max(1,fastest));elapsed+=dt;
            for(int i=0;i<n;i++)if(active[i]){
                double speed=v[i].length();if(speed<1e-8)continue;moved[i]=true;
                double next=Math.max(0,speed-model.friction()*dt);
                p[i]=p[i].add(v[i].mul(dt*(speed+next)/(2*speed)));v[i]=v[i].mul(next/speed);
                double r=balls.get(i).radius(),l=table.left()+r,right=table.right()-r,top=table.top()+r,bottom=table.bottom()-r;
                boolean nearRow=p[i].y()<=top+r*.7||p[i].y()>=bottom-r*.7;
                boolean corner=(p[i].x()<l+r*1.5||p[i].x()>right-r*1.5)&&nearRow;
                boolean middle=Math.abs(p[i].x()-(l+right)/2)<r*1.6&&nearRow;
                if(corner||middle){p[i]=new V(Math.max(l,Math.min(right,p[i].x())),Math.max(top,Math.min(bottom,p[i].y())));active[i]=false;potted[i]=true;v[i]=new V(0,0);continue;}
                double side=i==cueIndex?spin.side()*Math.exp(-elapsed*.6):0;
                if(p[i].x()<l||p[i].x()>right){p[i]=new V(Math.max(l,Math.min(right,p[i].x())),p[i].y());v[i]=new V(-v[i].x()*model.cushion(),v[i].y()+side*Math.abs(v[i].x())*.15);}
                if(p[i].y()<top||p[i].y()>bottom){p[i]=new V(p[i].x(),Math.max(top,Math.min(bottom,p[i].y())));v[i]=new V(v[i].x()-side*Math.abs(v[i].y())*.15,-v[i].y()*model.cushion());}
            }
            for(int i=0;i<n;i++)if(active[i])for(int j=i+1;j<n;j++)if(active[j]){
                V delta=p[j].sub(p[i]);double d=delta.length(),r=balls.get(i).radius()+balls.get(j).radius();
                if(d>=r||d<1e-7)continue;V normal=delta.mul(1/d);double approach=v[i].sub(v[j]).dot(normal);
                V correction=normal.mul((r-d+.001)*.5);p[i]=p[i].sub(correction);p[j]=p[j].add(correction);
                if(approach<=0)continue;
                double impulse=approach*.98;v[i]=v[i].sub(normal.mul(impulse));v[j]=v[j].add(normal.mul(impulse));moved[i]=moved[j]=true;
                if(!cueContact&&(i==cueIndex||j==cueIndex)){
                    V forward=i==cueIndex?normal:normal.mul(-1);v[cueIndex]=v[cueIndex].add(forward.mul(approach*spin.follow()*.35));cueContact=true;
                }
            }
            if(step%5==0)for(int i=0;i<n;i++)if(moved[i])append(paths.get(i),p[i]);
        }
        List<Trail> result=new ArrayList<>();
        for(int i=0;i<n;i++)if(moved[i]){append(paths.get(i),p[i]);result.add(new Trail(balls.get(i),List.copyOf(paths.get(i)),p[i],potted[i]));}
        return new Result(List.copyOf(result),truncated);
    }
    static void append(List<V> path,V point){
        V last=path.get(path.size()-1);if(point.sub(last).length()<.2)return;
        if(path.size()>1){V before=path.get(path.size()-2);V a=last.sub(before).unit(),b=point.sub(last).unit();if(a.dot(b)>.9995){path.set(path.size()-1,point);return;}}
        if(path.size()<256)path.add(point);
    }
}
