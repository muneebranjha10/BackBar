final class MusicGeometry {
    static boolean valid(int count,int width,int height,int rootWidth,int rootHeight,int y,float dp){
        return count>=3 && count<=5 && dp>0 && width>=rootWidth*.58f &&
            height>=30*dp && height<=128*dp && y>=rootHeight*.53f &&
            y+height*.5f<rootHeight && y+height>=rootHeight-145*dp;
    }
    static boolean validWindow(int count,int width,int height,int rootWidth,int rootHeight,
                               int y,float dp,int imeBottom){
        if(valid(count,width,height,rootWidth,rootHeight,y,dp))return true;
        int available=rootHeight-imeBottom;
        return imeBottom>0 && available>=height+72*dp &&
            valid(count,width,height,rootWidth,available,y,dp);
    }
    static boolean ownsOffset(float current,float last,int lift){
        return lift!=0 && Math.abs(current-last)<.01f;
    }
    static float baseTranslation(float current,float last,int lift){
        return ownsOffset(current,last,lift)?current+lift:current;
    }
    static int liftForKeyboard(int top,int height,int keyboardTop,float dp){
        if(height<=0 || height>144*dp || keyboardTop<height+72*dp)return 0;
        return Math.max(0,top+height+Math.round(4*dp)-keyboardTop);
    }
    static boolean searchHost(float alpha,int fullHeight,int shownHeight,float dp,int top,int bottom){
        return dp>0 && alpha>.05f && fullHeight>0 && fullHeight<=144*dp &&
            shownHeight>=fullHeight*.5f && top>=48*dp && top+fullHeight<=bottom+2*dp &&
            top+fullHeight>=bottom-145*dp;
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
