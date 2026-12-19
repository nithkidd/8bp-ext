import app.pocketguide.*;
import app.pocketguide.Geometry.*;
import java.util.*;
import java.io.*;

public final class CoreTest {
    static int checks;
    static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    static void near(double actual,double expected){check(Math.abs(actual-expected)<.001,"Expected "+expected+" got "+actual);}
    static Ball ball(double x,double y){return new Ball(new V(x,y),5,"Test",0xffffff00,1);}
    public static void main(String[] args)throws Exception{
        Table t=new Table(0,0,200,100);Ball cue=ball(30,40),object=ball(100,40);
        near(Geometry.circleHit(new V(0,0),new V(1,0),new V(20,0),5),15);
        check(Double.isInfinite(Geometry.circleHit(new V(0,0),new V(1,0),new V(-20,0),5)),"No backward collisions");
        check(Double.isInfinite(Geometry.circleHit(new V(0,0),new V(1,0),new V(20,20),5)),"Ray misses offset ball");
        near(Geometry.circleHit(new V(0,0),new V(1,0),new V(10,0),10),0);
        check(Double.isInfinite(Geometry.circleHit(new V(0,0),new V(-1,0),new V(10,0),10)),"Touching balls moving apart do not collide");
        Prediction touching=Geometry.predict(t,cue,new V(100,40),List.of(ball(40,40)),1);
        check(touching.contact()!=null,"Touching object ball produces contact");
        Prediction straight=Geometry.predict(t,cue,new V(150,40),List.of(object),2);
        near(straight.contact().x(),90);near(straight.contact().y(),40);
        check(straight.segments().stream().anyMatch(s->s.kind()==1),"Object path exists");
        check(straight.segments().stream().noneMatch(s->s.kind()==2),"Head-on zero spin has no tangent");
        Prediction draw=Geometry.predict(t,cue,new V(150,40),List.of(object),2,new Spin(0,-1));
        Segment drawLine=draw.segments().stream().filter(s->s.kind()==2).findFirst().orElseThrow();
        check(drawLine.to().x()<drawLine.from().x(),"Draw returns cue backwards");
        Prediction follow=Geometry.predict(t,cue,new V(150,40),List.of(object),2,new Spin(0,1));
        check(follow.segments().stream().anyMatch(s->s.kind()==2&&s.to().x()>s.from().x()),"Follow continues cue forward");
        Prediction bank=Geometry.predict(t,cue,new V(180,60),List.of(),2);
        check(bank.segments().size()>1,"Cushion creates rebound");
        Prediction english=Geometry.predict(t,cue,new V(180,60),List.of(),2,new Spin(1,0));
        check(!english.segments().equals(bank.segments()),"Side spin changes cushion trajectory");
        Prediction pocket=Geometry.predict(t,ball(100,50),new V(100,0),List.of(),3);
        check(pocket.pocketed() && pocket.segments().size()==1,"Center pocket terminates path");
        check(Geometry.predict(t,cue,cue.center(),List.of(),3).segments().isEmpty(),"Zero direction is safe");
        Random random=new Random(12);
        for(int i=0;i<500;i++){
            Prediction p=Geometry.predict(t,ball(10+random.nextDouble()*180,10+random.nextDouble()*80),new V(random.nextDouble()*200,random.nextDouble()*100),List.of(),3,new Spin(random.nextDouble()*2-1,random.nextDouble()*2-1));
            for(Segment s:p.segments())check(t.contains(s.from())&&t.contains(s.to())&&Double.isFinite(s.to().x()),"All rebounds stay in table");
        }
        int w=640,h=360;int[] pixels=new int[w*h];Arrays.fill(pixels,0xff101c28);
        rectangle(pixels,w,80,80,560,320,0xff34b9ac);
        circle(pixels,w,210,180,7,0xfff8f7ed);circle(pixels,w,400,180,7,0xffffcc00);
        circle(pixels,w,450,240,7,0xff194fd0);circle(pixels,w,150,260,7,0xffc51a28);
        Vision.Result vision=Vision.detect(pixels,w,h,null);
        check(vision.table()!=null,"Synthetic felt detected");
        check(vision.balls().size()==4,"Four synthetic balls detected, got "+vision.balls().size());
        check(vision.balls().stream().anyMatch(b->b.label().equals("Cue")),"White cue detected");
        check(vision.balls().stream().anyMatch(b->b.label().startsWith("Yellow")),"Yellow detected");
        near(vision.balls().get(0).center().x(),150);
        check(Vision.detect(new int[w*h],w,h,null).table()==null,"Blank frame abstains");
        circle(pixels,w,85,85,10,0xff050505);circle(pixels,w,555,85,10,0xff050505);
        circle(pixels,w,320,85,10,0xff050505);circle(pixels,w,300,220,7,0xff050505);
        Vision.Result pockets=Vision.detect(pixels,w,h,new Table(80,80,560,320));
        check(pockets.balls().size()==5,"Pocket mouths rejected, interior black ball retained: "+pockets.balls().size());
        check(pockets.balls().stream().filter(b->b.label().equals("Black")).count()==1,"Exactly one interior black ball");
        int[] widget=new int[10000];Arrays.fill(widget,0xffeeeeee);circle(widget,100,65,35,4,0xffef3045);
        Spin spin=SpinReader.read(widget,100,100,new Table(10,10,90,90));
        check(spin!=null&&spin.side()>.4&&spin.follow()>.4,"Spin marker position detected");
        check(SpinReader.read(new int[10000],100,100,new Table(10,10,90,90))==null,"Missing spin marker abstains");

        for(String path:args){try(DataInputStream in=new DataInputStream(new FileInputStream(path))){
            int rw=in.readInt(),rh=in.readInt();int[] frame=new int[rw*rh];for(int i=0;i<frame.length;i++)frame[i]=in.readInt();
            Vision.Result reference=Vision.detect(frame,rw,rh,null);
            System.out.println(path+": "+reference.message()+" table="+reference.table());
            for(Ball b:reference.balls())System.out.printf("  %s (%.1f,%.1f), radius %.1f, score %.2f%n",b.label(),b.center().x(),b.center().y(),b.radius(),b.confidence());
            check(reference.table()!=null,"Reference table detected: "+path);
        }}
        System.out.println("PASS: "+checks+" core assertions");
    }
    static void rectangle(int[] p,int w,int x0,int y0,int x1,int y1,int c){for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++)p[y*w+x]=c;}
    static void circle(int[] p,int w,int cx,int cy,int r,int c){for(int y=cy-r;y<=cy+r;y++)for(int x=cx-r;x<=cx+r;x++)if((x-cx)*(x-cx)+(y-cy)*(y-cy)<=r*r)p[y*w+x]=c;}
}
