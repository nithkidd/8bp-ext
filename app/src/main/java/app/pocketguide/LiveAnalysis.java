package app.pocketguide;

import java.util.*;
import app.pocketguide.Geometry.*;

/** Temporal state belongs to the analysis thread; published scenes are immutable. */
public final class LiveAnalysis {
    public record Scene(Table table,List<Ball> balls,Ball cue,V direction,Spin spin,boolean spinVisible,
                        Double power,boolean moving,ShotPhysics.Result prediction,String message) {}
    List<Ball> previous=List.of();long previousTime,aimTime,spinTime;V lastAim;Ball lastCue;
    Spin lastSpin=Spin.NONE;double lastPower;boolean wasMoving;double learnedSpeed;Scene lastScene;
    public void rememberSpin(Spin spin,long time){lastSpin=spin;spinTime=time;}
    public void reset(){previous=List.of();previousTime=aimTime=spinTime=0;lastAim=null;lastCue=null;lastSpin=Spin.NONE;lastPower=0;wasMoving=false;learnedSpeed=0;lastScene=null;}
    public Scene update(int[] pixels,int w,int h,Table calibrated,Table spinBounds,long time){
        Table previousTable=lastScene==null?calibrated:lastScene.table();
        ControlReader.SpinReading picker=ControlReader.spin(pixels,w,h,previousTable,spinBounds);
        if(picker!=null&&previousTable!=null&&picker.bounds().width()>previousTable.width()*.25&&lastScene!=null){
            lastSpin=picker.spin();spinTime=time;
            ShotPhysics.Result changed=ShotPhysics.Result.EMPTY;
            if(lastScene.cue()!=null&&lastScene.direction()!=null&&lastScene.power()!=null){List<Ball> objects=new ArrayList<>(lastScene.balls());objects.remove(lastScene.cue());changed=ShotPhysics.shot(previousTable,lastScene.cue(),lastScene.direction(),objects,lastScene.power(),lastSpin,ShotPhysics.Model.estimated(previousTable));}
            return new Scene(lastScene.table(),lastScene.balls(),lastScene.cue(),lastScene.direction(),lastSpin,true,lastScene.power(),false,changed,"LIVE | Spin picker visible; table temporarily covered");
        }
        Vision.Result detected=Vision.detect(pixels,w,h,calibrated);Table table=detected.table();
        if(table==null){reset();return new Scene(null,List.of(),null,null,Spin.NONE,false,null,false,ShotPhysics.Result.EMPTY,"LIVE | Looking for a clear table");}
        List<Ball> balls=new ArrayList<>(detected.balls());Ball cue=null;AimReader.Reading aim=null;double best=-1;
        for(Ball candidate:balls)if(candidate.label().equals("Cue")){
            AimReader.Reading value=AimReader.read(pixels,w,h,table,candidate,balls);
            double continuity=lastCue==null?0:Math.max(0,1-candidate.center().sub(lastCue.center()).length()/Math.max(1,table.width()*.2));
            int sample=pixels[Math.max(0,Math.min(h-1,(int)Math.round(candidate.center().y())))*w+Math.max(0,Math.min(w-1,(int)Math.round(candidate.center().x())))];
            int red=(sample>>16)&255,green=(sample>>8)&255,blue=sample&255;
            double cream=red-blue>10&&red-blue<75&&green-blue>5?.35:0;
            double score=(value==null?0:2+value.confidence())+continuity+cream+candidate.confidence()*.1;
            if(score>best){best=score;cue=candidate;aim=value;}
        }
        if(aim!=null){lastAim=aim.direction();aimTime=time;}
        V direction=time-aimTime<=1_500_000_000L?lastAim:null;
        ControlReader.SpinReading readSpin=picker!=null?picker:ControlReader.spin(pixels,w,h,table,spinBounds);
        if(readSpin!=null){lastSpin=readSpin.spin();spinTime=time;}
        Spin spin=time-spinTime<30_000_000_000L?lastSpin:Spin.NONE;
        Double power=ControlReader.power(pixels,w,h,table);
        double dt=(time-previousTime)/1_000_000_000.0;boolean moving=false;List<V> velocities=new ArrayList<>();boolean[] used=new boolean[previous.size()];
        for(Ball ball:balls){
            V velocity=new V(0,0);int nearest=-1;double distance=table.width()*.3;
            if(dt>.03&&dt<.8)for(int i=0;i<previous.size();i++)if(!used[i]&&sameColor(ball,previous.get(i))){double d=ball.center().sub(previous.get(i).center()).length();if(d<distance){distance=d;nearest=i;}}
            if(nearest>=0){used[nearest]=true;if(distance>Math.max(.9,ball.radius()*.18)){velocity=ball.center().sub(previous.get(nearest).center()).mul(1/dt);if(velocity.length()>table.width()*.025)moving=true;}}
            velocities.add(velocity);
        }
        int cueIndex=cue==null?-1:balls.indexOf(cue);ShotPhysics.Model defaults=ShotPhysics.Model.estimated(table);
        if(moving&&!wasMoving&&lastPower>.12&&cueIndex>=0){
            double speed=velocities.get(cueIndex).length()/Math.pow(lastPower,.75);
            if(speed>table.width()*.3&&speed<table.width()*6)learnedSpeed=learnedSpeed==0?speed:learnedSpeed*.7+speed*.3;
        }
        ShotPhysics.Model model=new ShotPhysics.Model(learnedSpeed==0?defaults.maxSpeed():learnedSpeed,defaults.friction(),defaults.cushion());
        ShotPhysics.Result prediction=ShotPhysics.Result.EMPTY;
        if(moving)prediction=ShotPhysics.simulate(table,balls,velocities,cueIndex,spin,model);
        else if(cue!=null&&direction!=null&&power!=null&&power>.02){List<Ball> objects=new ArrayList<>(balls);objects.remove(cue);prediction=ShotPhysics.shot(table,cue,direction,objects,power,spin,model);}
        if(power!=null)lastPower=power;
        previous=List.copyOf(balls);previousTime=time;lastCue=cue;wasMoving=moving;
        String message="LIVE | "+balls.size()+" balls | "+(moving?"Moving":direction==null?"Aim ?":"Aim live")+
            " | Power "+(power==null?"?":Math.round(power*100)+"%")+" | Spin "+(readSpin!=null?"live":spinTime>0?"last seen":"?")+" | distance estimated";
        lastScene=new Scene(table,List.copyOf(balls),cue,direction,spin,readSpin!=null,power,moving,prediction,message);return lastScene;
    }
    static boolean sameColor(Ball a,Ball b){return a.label().equals(b.label())||a.color()==b.color();}
}
