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
        double expected=table.width()/70; // Reference table's ball diameter is about 1/35 of width.
        List<Ball> balls=new ArrayList<>();
        for(Component c:components(mask,w,h)) {
            double diameter=(c.width()+c.height())/2.0;
            double ratio=c.width()/(double)c.height();
            double fill=c.count/(double)(c.width()*c.height());
            if(diameter<expected*1.1 || diameter>expected*3.3 || ratio<.60 || ratio>1.65 || fill<.43) continue;
            double cx=(c.left+c.right)/2.0,cy=(c.top+c.bottom)/2.0;
            int[] bins=new int[36];int white=0,dark=0,colored=0;
            for(int i:c.indices) {
                if(sats[i]<.25 && values[i]>.72) white++;
                if(values[i]<.23) dark++;
                if(sats[i]>.42 && values[i]>.3) {bins[Math.min(35,(int)hues[i]/10)]++;colored++;}
            }
            boolean boundary=c.left<=x0 || c.right>=x1 || c.top<=y0 || c.bottom>=y1;
            double mouth=expected*3;
            boolean pocketColumn=Math.min(Math.abs(cx-table.left()),Math.abs(cx-table.right()))<mouth || Math.abs(cx-(table.left()+table.right())/2)<mouth;
            boolean pocketRow=Math.min(Math.abs(cy-table.top()),Math.abs(cy-table.bottom()))<mouth;
            if(boundary && pocketColumn && pocketRow && dark>c.count*.55)continue;
            String label;int color;
            if(white>c.count*.65 && colored<c.count*.12) {label="Cue";color=0xfff4f5e9;}
            else if(dark>c.count*.55 && colored<c.count*.15) {label="Black";color=0xff999999;}
            else {
                int best=0;for(int j=1;j<36;j++) if(bins[j]>bins[best]) best=j;
                int hue=best*10+5;
                if(hue<13 || hue>=345) {label="Red / maroon";color=0xffff6b77;}
                else if(hue<40) {label="Orange";color=0xffffa24d;}
                else if(hue<75) {label="Yellow";color=0xffffdf62;}
                else if(hue<175) {label="Green";color=0xff7bde82;}
                else if(hue<260) {label="Blue";color=0xff6ba9ff;}
                else {label="Purple";color=0xffce8fff;}
                if(white>c.count*.28) label+=" stripe?";
            }
            double confidence=Math.min(.95,.45+fill*.35+(1-Math.min(1,Math.abs(1-ratio)))*.15);
            balls.add(new Ball(new V(cx,cy),diameter/2,label,color,confidence));
        }
        balls.sort(Comparator.comparingDouble(b->b.center().x()));
        if(balls.size()>16) {balls.sort(Comparator.comparingDouble(Ball::confidence).reversed());balls=new ArrayList<>(balls.subList(0,16));}
        return new Result(table,balls,balls.size()+" candidates. Verify rings; Cue and Ball allow manual corrections.");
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
