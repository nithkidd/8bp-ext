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
        check(vision.balls().stream().anyMatch(b->b.identity().colorName().equals("Yellow")),"Yellow detected");
        near(vision.balls().get(0).center().x(),150);
        check(Vision.detect(new int[w*h],w,h,null).table()==null,"Blank frame abstains");
        circle(pixels,w,85,85,10,0xff050505);circle(pixels,w,555,85,10,0xff050505);
        circle(pixels,w,320,85,10,0xff050505);circle(pixels,w,300,220,7,0xff050505);
        Vision.Result pockets=Vision.detect(pixels,w,h,new Table(80,80,560,320));
        check(pockets.balls().size()==5,"Pocket mouths rejected, interior black ball retained: "+pockets.balls().size());
        check(pockets.balls().stream().filter(b->b.identity().number()!=null&&b.identity().number()==8).count()==1,"Exactly one interior black ball");
        int[] widget=new int[10000];Arrays.fill(widget,0xffeeeeee);circle(widget,100,65,35,4,0xffef3045);
        Spin spin=SpinReader.read(widget,100,100,new Table(10,10,90,90));
        check(spin!=null&&spin.side()>.4&&spin.follow()>.4,"Spin marker position detected");
        check(SpinReader.read(new int[10000],100,100,new Table(10,10,90,90))==null,"Missing spin marker abstains");


        ShotPhysics.Model model=new ShotPhysics.Model(200,80,.8);
        Ball physicsCue=ball(30,35),target=ball(95,35),third=ball(120,35);
        ShotPhysics.Result weak=ShotPhysics.shot(t,physicsCue,new V(1,0),List.of(target,third),.05,Spin.NONE,model);
        check(weak.trails().size()==1,"Low power stops before the object ball");
        check(weak.trails().get(0).stop().x()<85,"Low power cannot reach contact");
        ShotPhysics.Result strong=ShotPhysics.shot(t,physicsCue,new V(1,0),List.of(target,third),1,Spin.NONE,model);
        check(strong.trails().stream().anyMatch(path->path.ball()==third),"Chained collision moves third ball");
        check(strong.trails().stream().anyMatch(path->path.ball()==target),"Object ball receives a colored trail");
        for(ShotPhysics.Trail trail:strong.trails())for(V point:trail.points())check(t.contains(point)&&Double.isFinite(point.x()),"Finite physical paths remain in table");
        check(ShotPhysics.shot(t,physicsCue,new V(1,0),List.of(target),0,Spin.NONE,model).trails().isEmpty(),"Zero power means no movement");
        ShotPhysics.Result spinDraw=ShotPhysics.shot(t,physicsCue,new V(1,0),List.of(target),1,new Spin(0,-1),model);
        check(!spinDraw.equals(ShotPhysics.shot(t,physicsCue,new V(1,0),List.of(target),1,Spin.NONE,model)),"Spin changes finite-distance collision response");
        int[] live=new int[w*h];Arrays.fill(live,0xff101c28);rectangle(live,w,80,80,560,320,0xff34b9ac);
        circle(live,w,210,180,7,0xfff8f7ed);circle(live,w,400,180,7,0xffffcc00);
        rectangle(live,w,220,179,300,181,0xffeeeeee);
        Vision.Result guided=Vision.detect(live,w,h,null);
        check(guided.balls().size()==2,"Thin game guideline does not merge the cue ball");
        Ball guidedCue=guided.balls().stream().filter(b->b.label().equals("Cue")).findFirst().orElseThrow();
        AimReader.Reading readAim=AimReader.read(live,w,h,guided.table(),guidedCue,guided.balls());
        check(readAim!=null&&readAim.direction().x()>.98,"Automatic cue aim follows a horizontal guideline");
        Arrays.fill(live,0xff101c28);rectangle(live,w,80,80,560,320,0xff34b9ac);circle(live,w,210,180,7,0xfff8f7ed);circle(live,w,400,180,7,0xffffcc00);
        check(AimReader.read(live,w,h,new Table(80,80,560,320),guidedCue,List.of())==null,"No aiming line means unknown, not invented direction");
        circle(live,w,600,40,18,0xffeeeeee);circle(live,w,607,33,3,0xffef3045);
        ControlReader.SpinReading autoSpin=ControlReader.spin(live,w,h,new Table(80,80,560,320),null);
        check(autoSpin!=null&&autoSpin.spin().side()>.4&&autoSpin.spin().follow()>.4,"Spin widget located without manual calibration");
        rectangle(live,w,22,245,75,248,0xffd6c593);
        Double power=ControlReader.power(live,w,h,new Table(80,80,560,320));
        check(power!=null&&power>.45&&power<.6,"Cue pull position gives intermediate power");
        check(ControlReader.power(new int[w*h],w,h,new Table(80,80,560,320))==null,"Hidden power control remains unknown");
        LiveAnalysis tracker=new LiveAnalysis();
        LiveAnalysis.Scene initial=tracker.update(live,w,h,null,null,1_000_000_000L);
        circle(live,w,210,180,8,0xff34b9ac);circle(live,w,240,180,7,0xfff8f7ed);
        LiveAnalysis.Scene shifted=tracker.update(live,w,h,null,null,1_250_000_000L);
        check(shifted.cue()!=null&&shifted.cue().center().x()>235,"Cue ball reacquired in a new location");
        check(shifted.moving(),"Ball movement updates automatically between frames");
        check(!shifted.prediction().trails().isEmpty(),"Observed velocities produce live moving-ball predictions");
        tracker.reset();check(tracker.update(new int[w*h],w,h,null,null,2_000_000_000L).balls().isEmpty(),"Losing the table clears stale balls");


        int[] overlayFrame=new int[w*h];Arrays.fill(overlayFrame,0xff101c28);rectangle(overlayFrame,w,80,80,560,320,0xff34b9ac);circle(overlayFrame,w,210,180,7,0xfff8f7ed);circle(overlayFrame,w,400,180,7,0xffffcc00);
        rectangle(overlayFrame,w,220,178,340,182,0xff07111c);rectangle(overlayFrame,w,220,179,340,181,0xff67e8ce);
        for(int k=0;k<90;k++){int x=220+k,y=184+k/3;overlayFrame[y*w+x]=0xffeeeeee;overlayFrame[(y+1)*w+x]=0xffeeeeee;}
        Vision.Result withoutFeedback=Vision.detect(overlayFrame,w,h,null);
        check(withoutFeedback.balls().size()==2,"Overlay paths do not create ball candidates");
        Ball overlayCue=withoutFeedback.balls().stream().filter(b->b.label().equals("Cue")).findFirst().orElseThrow();
        AimReader.Reading newAngle=AimReader.read(overlayFrame,w,h,withoutFeedback.table(),overlayCue,withoutFeedback.balls());
        check(newAngle!=null&&newAngle.direction().y()>.2,"Cue rotation follows the game line rather than the overlay's old cyan path");

        int[] halo=overlayFrame.clone();
        for(int y=165;y<=195;y++)for(int x=195;x<=225;x++){double d=Math.hypot(x-210,y-180);if(d>10.5&&d<13.5)halo[y*w+x]=0xff07111c;if(d>11.5&&d<12.5)halo[y*w+x]=0xfff4f5e9;}
        Vision.Result haloVision=Vision.detect(halo,w,h,null);
        check(haloVision.balls().stream().anyMatch(b->b.label().equals("Cue")&&Math.abs(b.center().x()-210)<1),"Visible outer halo preserves cue identity and center");
        int[] picker=live.clone();circle(picker,w,320,190,100,0xffeeeeee);circle(picker,w,360,245,8,0xffef3045);
        LiveAnalysis pickerTracker=new LiveAnalysis();LiveAnalysis.Scene beforePicker=pickerTracker.update(live,w,h,null,null,3_000_000_000L);
        LiveAnalysis.Scene duringPicker=pickerTracker.update(picker,w,h,null,null,3_250_000_000L);
        check(duringPicker.spinVisible()&&duringPicker.spin().side()>.4&&duringPicker.spin().follow()<-.5,"Large in-game spin picker read automatically");
        check(duringPicker.balls().equals(beforePicker.balls()),"Spin picker does not replace hidden table with bogus balls");

        int[] numbered=new int[100*100];Arrays.fill(numbered,0xff34b9ac);circle(numbered,100,30,30,12,0xffffcc00);
        BallIdentity solid=BallIdentity.read(numbered,100,100,new V(30,30),12);
        check(solid.number()!=null&&solid.number()==1&&solid.kind()==BallIdentity.Kind.SOLID,"Yellow solid is identified as 1");
        circle(numbered,100,70,30,12,0xffeeeeee);
        for(int y=25;y<=35;y++)for(int x=58;x<=82;x++)if((x-70)*(x-70)+(y-30)*(y-30)<=144)numbered[y*100+x]=0xffffcc00;
        BallIdentity stripe=BallIdentity.read(numbered,100,100,new V(70,30),12);
        check(stripe.number()!=null&&stripe.number()==9&&stripe.kind()==BallIdentity.Kind.STRIPE,"Yellow stripe is identified as 9");
        circle(numbered,100,30,70,12,0xff070707);check(BallIdentity.read(numbered,100,100,new V(30,70),12).number()==8,"Black ball is identified as 8");
        circle(numbered,100,70,70,12,0xfff0efe0);check(BallIdentity.read(numbered,100,100,new V(70,70),12).kind()==BallIdentity.Kind.CUE,"White ball is cue, never numbered");

        circle(numbered,100,70,70,12,0xff141414);circle(numbered,100,70,70,8,0xfff0efe0);
        check(BallIdentity.read(numbered,100,100,new V(70,70),12).kind()==BallIdentity.Kind.CUE,"Cue identity survives the game's dark edge and shading");

        Ball bankTarget=ball(180,87);ShotPhysics.Result physicalBank=ShotPhysics.shot(t,ball(40,35),new V(1,.5),List.of(bankTarget),1,Spin.NONE,model);
        check(physicalBank.trails().stream().anyMatch(path->path.ball()==bankTarget),"Cue bank reaches an object ball after the rail");
        check(physicalBank.trails().stream().anyMatch(path->path.points().stream().anyMatch(point->point.y()>94)),"Finite-power bank path includes the rail contact");
        circle(numbered,100,30,30,12,0xffc40238);check(BallIdentity.read(numbered,100,100,new V(30,30),12).number()==3,"Reference-game crimson is red 3, not purple");
        circle(numbered,100,30,30,12,0xff6d001f);check(BallIdentity.read(numbered,100,100,new V(30,30),12).number()==7,"Dark maroon is 7, not red 3");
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
