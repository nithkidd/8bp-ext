package app.pocketguide;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import app.pocketguide.Geometry.*;

/** Heuristic felt and circular foreground detector. Never reads game memory. */
public final class Vision {
    public record Result(Table table, List<Ball> balls, String message) {}

    public static Result detect(int[] pixels,int w,int h,Table calibrated) {
        float[] hues=new float[w*h],sats=new float[w*h],values=new float[w*h];
        for(int i=0;i<pixels.length;i++) {
            int c=pixels[i]; float r=((c>>16)&255)/255f,g=((c>>8)&255)/255f,b=(c&255)/255f;
            float max=Math.max(r,Math.max(g,b)), min=Math.min(r,Math.min(g,b)),delta=max-min;
            float hue=delta==0?0:max==r?60*((g-b)/delta%6):max==g?60*((b-r)/delta+2):60*((r-g)/delta+4);
            hues[i]=hue<0?hue+360:hue; sats[i]=max==0?0:delta/max;values[i]=max;
        }
        Table table=calibrated;
        if(table==null) {
            boolean[] felt=new boolean[w*h];
            for(int i=0;i<felt.length;i++) felt[i]=hues[i]>105 && hues[i]<200 && sats[i]>.28 && values[i]>.22;
            List<Component> regions=components(felt,w,h);
            Component region=regions.stream().filter(c->c.count>w*h*.12 && c.width()>c.height()*1.4)
                    .max(Comparator.comparingInt(c->c.count)).orElse(null);
            if(region==null) return new Result(null,List.of(),"Table not found. Use Table to mark the felt corners.");
            // Quantiles trim narrow decorative rails that share the felt color.
            int[] rows=new int[h], cols=new int[w];
            for(int index:region.indices) { rows[index/w]++;cols[index%w]++; }
            int left=w,right=0,top=h,bottom=0;
            for(int x=region.left;x<=region.right;x++) if(cols[x]>region.height()*.65) {left=Math.min(left,x);right=x;}
            for(int y=region.top;y<=region.bottom;y++) if(rows[y]>region.width()*.65) {top=Math.min(top,y);bottom=y;}
            if(right-left<60 || bottom-top<30) return new Result(null,List.of(),"Use Table to mark the felt corners.");
            table=new Table(left,top,right,bottom);
        }
        int x0=Math.max(0,(int)table.left()+2),x1=Math.min(w-1,(int)table.right()-2);
        int y0=Math.max(0,(int)table.top()+2),y1=Math.min(h-1,(int)table.bottom()-2);
        float[] feltH=new float[w*h],feltV=new float[w*h]; int sample=0;
        for(int y=y0;y<=y1;y+=3) for(int x=x0;x<=x1;x+=3) {
            int i=y*w+x;
            if(hues[i]>105 && hues[i]<200 && sats[i]>.28) {feltH[sample]=hues[i];feltV[sample++]=values[i];}
        }
        if(sample<20) return new Result(table,List.of(),"Felt is obscured. Wait for a clear, stationary table and scan again.");
        Arrays.sort(feltH,0,sample);Arrays.sort(feltV,0,sample);
        float baseH=feltH[sample/2],baseV=feltV[sample/2];
        boolean[] mask=new boolean[w*h];
        for(int y=y0;y<=y1;y++) for(int x=x0;x<=x1;x++) {
            int i=y*w+x;
            float dh=Math.abs(hues[i]-baseH);dh=Math.min(dh,360-dh);
            mask[i]=sats[i]<.24 || dh>25 || values[i]<baseV*.62;
        }
        mask=open(mask,w,h);
        double expected=table.width()/70; // Reference table's ball diameter is about 1/35 of width.
        List<Ball> balls=new ArrayList<>();
        for(Component c:components(mask,w,h)) {
            double diameter=(c.width()+c.height())/2.0;
            double ratio=c.width()/(double)c.height();
            double fill=c.count/(double)(c.width()*c.height());
            if(diameter<expected*1.5 || diameter>expected*3.3 || ratio<.60 || ratio>1.65 || fill<.43) continue;
            double cx=(c.left+c.right)/2.0,cy=(c.top+c.bottom)/2.0;
            int[] bins=new int[36];int white=0,dark=0,colored=0,core=0;
            for(int i:c.indices) {
                if(Math.hypot(i%w-cx,i/w-cy)>diameter*.3)continue;core++;
                if(sats[i]<.25 && values[i]>.72) white++;
                if(values[i]<.23) dark++;
                if(sats[i]>.42 && values[i]>.3) {bins[Math.min(35,(int)hues[i]/10)]++;colored++;}
            }
            boolean boundary=c.left<=x0 || c.right>=x1 || c.top<=y0 || c.bottom>=y1;
            double mouth=expected*3;
            boolean pocketColumn=Math.min(Math.abs(cx-table.left()),Math.abs(cx-table.right()))<mouth || Math.abs(cx-(table.left()+table.right())/2)<mouth;
            boolean pocketRow=Math.min(Math.abs(cy-table.top()),Math.abs(cy-table.bottom()))<mouth;
            if(boundary && pocketColumn && pocketRow && dark>core*.55)continue;
            String label;int color;
            if(white>core*.65 && colored<core*.12) {label="Cue";color=0xfff4f5e9;}
            else if(dark>core*.55 && colored<core*.15) {label="Black";color=0xffb5c5ff;}
            else {
                int best=0;for(int j=1;j<36;j++) if(bins[j]>bins[best]) best=j;
                int hue=best*10+5;
                if(hue<13 || hue>=330) {label="Red / maroon";color=0xffff3151;}
                else if(hue<40) {label="Orange";color=0xffff922e;}
                else if(hue<75) {label="Yellow";color=0xffffeb00;}
                else if(hue<175) {label="Green";color=0xff56ff6a;}
                else if(hue<260) {label="Blue";color=0xff398dff;}
                else {label="Purple";color=0xffdc62ff;}
                if(white>core*.28) label+=" stripe?";
            }
            double confidence=Math.min(.95,.45+fill*.35+(1-Math.min(1,Math.abs(1-ratio)))*.15);
            BallIdentity identity=BallIdentity.read(pixels,w,h,new V(cx,cy),diameter/2);
            if(identity.colorName().equals("Maroon"))color=0xffe16a98;
            if(identity.kind()==BallIdentity.Kind.CUE){label="Cue";color=0xfff4f5e9;}
            else if(identity.number()!=null||identity.kind()!=BallIdentity.Kind.UNKNOWN)label=identity.label();
            else if(label.equals("Cue"))label=identity.colorName()+" ?";
            balls.add(new Ball(new V(cx,cy),diameter/2,label,color,confidence,identity));
        }
        int[] occurrences=new int[16];for(Ball ball:balls)if(ball.identity().number()!=null)occurrences[ball.identity().number()]++;
        for(int i=0;i<balls.size();i++){Ball ball=balls.get(i);if(ball.identity().number()!=null&&occurrences[ball.identity().number()]>1){BallIdentity identity=ball.identity().uncertain();balls.set(i,new Ball(ball.center(),ball.radius(),identity.label(),ball.color(),ball.confidence(),identity));}}
        balls.sort(Comparator.comparingDouble(b->b.center().x()));
        if(balls.size()>16) {balls.sort(Comparator.comparingDouble(Ball::confidence).reversed());balls=new ArrayList<>(balls.subList(0,16));}
        return new Result(table,balls,balls.size()+" candidates. Verify rings; Cue and Ball allow manual corrections.");
    }

    private static boolean[] open(boolean[] mask,int w,int h){
        boolean[] eroded=new boolean[mask.length],out=new boolean[mask.length];
        for(int y=2;y<h-2;y++)for(int x=2;x<w-2;x++){
            boolean full=true;for(int oy=-2;oy<=2&&full;oy++)for(int ox=-2;ox<=2;ox++)if(!mask[(y+oy)*w+x+ox]){full=false;break;}
            eroded[y*w+x]=full;
        }
        for(int y=2;y<h-2;y++)for(int x=2;x<w-2;x++)if(eroded[y*w+x])for(int oy=-2;oy<=2;oy++)for(int ox=-2;ox<=2;ox++)out[(y+oy)*w+x+ox]=true;
        return out;
    }
    private static class Component {
        int left=Integer.MAX_VALUE,top=Integer.MAX_VALUE,right,bottom,count;
        List<Integer> indices=new ArrayList<>();
        int width(){return right-left+1;}int height(){return bottom-top+1;}
    }
    private static List<Component> components(boolean[] mask,int w,int h) {
        List<Component> out=new ArrayList<>();int[] queue=new int[mask.length];
        for(int seed=0;seed<mask.length;seed++) if(mask[seed]) {
            Component c=new Component();int head=0,tail=0;queue[tail++]=seed;mask[seed]=false;
            while(head<tail) {
                int i=queue[head++],x=i%w,y=i/w;
                c.left=Math.min(c.left,x);c.right=Math.max(c.right,x);c.top=Math.min(c.top,y);c.bottom=Math.max(c.bottom,y);
                c.count++;c.indices.add(i);
                if(x>0 && mask[i-1]) {mask[i-1]=false;queue[tail++]=i-1;}
                if(x<w-1 && mask[i+1]) {mask[i+1]=false;queue[tail++]=i+1;}
                if(y>0 && mask[i-w]) {mask[i-w]=false;queue[tail++]=i-w;}
                if(y<h-1 && mask[i+w]) {mask[i+w]=false;queue[tail++]=i+w;}
            }
            out.add(c);
        }
        return out;
    }
}
