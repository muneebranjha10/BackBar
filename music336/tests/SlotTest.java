public class SlotTest {
 public static void main(String[] args){
   int passed=0;
   for(int n=0;n<=8;n++) for(int width:new int[]{720,945,1080,1440})for(float dp:new float[]{1.5f,2,2.5f,3,4}){
     int h=(int)(56*dp);
     if(MusicGeometry.valid(n,width,h,width,2*width,2*width-h,dp)!=(n>=3&&n<=6))throw new AssertionError();
     if(MusicGeometry.valid(n,width,h,width,2*width,0,dp)||MusicGeometry.valid(n,width,h,width,2*width,2*width,dp))throw new AssertionError();
     passed+=3;
   }
   float last=0;
   for(int j=0;j<=220;j++){
     float v=MusicGeometry.ease(j/220f);
     if(v<last||v>1)throw new AssertionError();
     last=v;
   }
   if(last!=1)throw new AssertionError();
   System.out.println("Passed "+passed+" geometry checks and 221 animation samples");
 }
}
