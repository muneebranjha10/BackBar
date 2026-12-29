final class MusicGeometry {
 static boolean valid(int count, int w, int h, int rootW, int rootH, int y, float dp) {
    return count>=3 && count<=6 && w>=rootW*.58f && h>=30*dp && h<=128*dp &&
           y>=rootH*.53f && y+h*.5f<rootH && y+h>=rootH-145*dp;
 }
 static float ease(float t){float q=1-t;return 1-q*q*q;}
}
