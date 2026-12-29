final class MusicGeometry {
    static boolean valid(int count,int width,int height,int rootWidth,int rootHeight,int y,float dp){
        return count>=3 && count<=5 && dp>0 && width>=rootWidth*.58f &&
            height>=30*dp && height<=128*dp && y>=rootHeight*.53f &&
            y+height*.5f<rootHeight && y+height>=rootHeight-145*dp;
    }
    static boolean safeHost(int height,float dp,int navTop,int navBottom,int top,int bottom){
        return height>0 && height<=144*dp && bottom>=navTop-32*dp && top<=navBottom+32*dp;
    }
    static boolean usable(float alpha,int fullHeight,int shownHeight,float dp,
                          int navTop,int navBottom,int top,int bottom){
        return alpha>.05f && fullHeight>0 && fullHeight<=144*dp && shownHeight>=fullHeight*.5f &&
            bottom>top && navBottom>navTop && safeHost(shownHeight,dp,navTop,navBottom,top,bottom);
    }
    static boolean canTap(int index,int reported,int actual){
        return reported==actual && actual>=3 && actual<=5 && index>=0 && index<actual;
    }
    static boolean inside(float x,float y,int width,int height){
        return x>=0 && y>=0 && x<width && y<height;
    }
    static float center(int position,float width,float dp){
        return 4f*dp+(position+.5f)*width;
    }
}
