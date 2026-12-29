class RowTest {
    static void check(boolean x){if(!x)throw new AssertionError();}
    public static void main(String[] args) {
        for(int density=1;density<=4;density++)for(int n=2;n<=7;n++){
            int[][] a=new int[n][4];
            int w=n*72*density,b=800*density;
            for(int i=0;i<n;i++)a[i]=new int[]{i*72*density,700*density,(i+1)*72*density,772*density};
            check(Row.valid(w,b,density,a,1)==(n>=3&&n<=6));
            check(!Row.valid(w,b,density,a,0));
            check(!Row.valid(w,b,density,a,2));
            check(!Row.valid(w,b+150*density,density,a,1));
            a[1]=a[0];check(!Row.valid(w,b,density,a,1));
        }
        System.out.println("120 geometry and selection checks passed");
    }
}
