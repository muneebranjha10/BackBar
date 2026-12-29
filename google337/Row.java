import java.util.*;
final class Row {
    // Screen pixels, sorted left to right including RTL.
    static boolean valid(int width,int bottom,float dp,int[][] items,int selected) {
        if (width<=0 || dp<=0 || items.length<3 || items.length>6 || selected!=1) return false;
        float slot=width/(float)items.length;
        for(int i=0;i<items.length;i++) {
            int[] r=items[i];
            float h=r[3]-r[1], w=r[2]-r[0];
            if(h<32*dp || h>104*dp || w<.39f*slot || w>1.28f*slot ||
               Math.abs((r[0]+r[2])*.5f-(i+.5f)*slot)>.34f*slot ||
               bottom-r[3]>76*dp || r[3]>bottom+4*dp ||
               Math.abs(r[1]-items[0][1])>12*dp || Math.abs(r[3]-items[0][3])>12*dp) return false;
        }
        return true;
    }
    static float center(int position,float slot,float dp){return slot*(position+.5f);}
    static float size(float base,float scale,float slot,float height,float label){
        return Math.min(base*scale,Math.min(.58f*slot,height*(.56f-.16f*label)));
    }
}
