package app.pocketguide;

import app.pocketguide.Geometry.V;

/** Canonical eight-ball identities inferred from visible color and white pattern, not OCR. */
public record BallIdentity(Integer number,Kind kind,double confidence,String colorName) {
    public enum Kind { CUE,SOLID,STRIPE,UNKNOWN }
    public static BallIdentity unknown(String color){return new BallIdentity(null,Kind.UNKNOWN,0,color);}
    public BallIdentity uncertain(){return new BallIdentity(null,kind,confidence*.5,colorName);}
    public String label(){return kind==Kind.CUE?"Cue":(number==null?"?":number.toString())+" "+colorName+" "+kind.name().toLowerCase(java.util.Locale.US);}
    public static BallIdentity read(int[] pixels,int w,int h,V center,double radius){
        int total=0,white=0,outer=0,outerWhite=0,dark=0,colored=0;double redTotal=0;int redCount=0;int[] colors=new int[7];
        int left=Math.max(0,(int)(center.x()-radius)),right=Math.min(w-1,(int)(center.x()+radius));
        int top=Math.max(0,(int)(center.y()-radius)),bottom=Math.min(h-1,(int)(center.y()+radius));
        for(int y=top;y<=bottom;y++)for(int x=left;x<=right;x++){
            double normalized=Math.hypot(x-center.x(),y-center.y())/radius;if(normalized>.86)continue;
            int c=pixels[y*w+x],r=(c>>16)&255,g=(c>>8)&255,b=c&255,min=Math.min(r,Math.min(g,b)),max=Math.max(r,Math.max(g,b)),delta=max-min;
            boolean neutral=min>145&&delta<65;total++;if(neutral)white++;if(normalized>.53){outer++;if(neutral)outerWhite++;}if(max<90)dark++;
            if(max<90||delta<max*.4)continue;colored++;
            double hue=delta==0?0:max==r?60.0*((g-b)/(double)delta%6):max==g?60.0*((b-r)/(double)delta+2):60.0*((r-g)/(double)delta+4);if(hue<0)hue+=360;
            int index=-1;
            if(hue<13||hue>=330){index=2;redTotal+=r;redCount++;}
            else if(hue<40)index=4;else if(hue<80)index=0;else if(hue>=90&&hue<175)index=5;else if(hue>=190&&hue<260)index=1;else if(hue>=265&&hue<330)index=3;
            if(index>=0)colors[index]++;
        }
        if(total<12||outer<8)return unknown("Ball");
        double whites=white/(double)total,edgeWhite=outerWhite/(double)outer,chromatic=colored/(double)total;
        if((edgeWhite>.75&&chromatic<.1)||(whites>.43&&edgeWhite>.22&&chromatic<.08))return new BallIdentity(null,Kind.CUE,.9,"White");
        if(dark>total*.65&&chromatic<.12)return new BallIdentity(8,Kind.SOLID,.85,"Black");
        int best=0;for(int i=1;i<colors.length;i++)if(colors[i]>colors[best])best=i;
        String[] names={"Yellow","Blue","Red","Purple","Orange","Green","Maroon"};int[] solids={1,2,3,4,5,6,7};
        double colorConfidence=colors[best]/(double)Math.max(1,colored);
        if(best==2&&redCount>0){double red=redTotal/redCount;if(red<145)best=6;else if(red<180)return new BallIdentity(null,Kind.UNKNOWN,.4,"Red / maroon");}
        Kind kind=whites>.22&&chromatic>.14?Kind.STRIPE:whites<.19&&edgeWhite<.2&&chromatic>.45?Kind.SOLID:Kind.UNKNOWN;
        double confidence=colorConfidence*(kind==Kind.UNKNOWN?.45:.9);
        Integer number=colorConfidence>.65&&kind!=Kind.UNKNOWN?solids[best]+(kind==Kind.STRIPE?8:0):null;
        return new BallIdentity(number,kind,confidence,names[best]);
    }
}
