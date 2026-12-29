package tabs;

// JVM fixture matching the pinned classes3.dex. No test classes go into the APK.
final class Perf {
    static final String[] NAMES = {"Ultra", "Balanced", "Performance", "Potato"};
    private static final int[][] VALUES = {
        {100,100,100,100}, {70,65,115,55}, {30,30,135,20}, {0,0,150,0}
    };

    static final class Profile {
        final int mode, blur, lens, speed, shadow;
        final boolean auto;

        Profile(int m, int b, int l, int s, int h, boolean a) {
            mode=m; blur=b; lens=l; speed=s; shadow=h; auto=a;
        }

        static Profile preset(int i, boolean auto) {
            int[] p = VALUES[i];
            return new Profile(i, p[0], p[1], p[2], p[3], auto);
        }

        String encode() {
            return mode+","+blur+","+lens+","+speed+","+shadow+","+(auto ? 1 : 0);
        }

        static Profile parse(String text) {
            if (text == null) return null;
            String[] parts = text.split(",", -1);
            if (parts.length != 6) return null;
            int[] data = new int[6];
            int[] min = {0,0,0,50,0,0}, max = {3,100,100,200,100,1};
            try {
                for (int i=0; i<data.length; ++i) {
                    data[i] = Integer.parseInt(parts[i]);
                    if (data[i]<min[i] || data[i]>max[i]) return null;
                }
            } catch (NumberFormatException e) { return null; }
            return new Profile(data[0],data[1],data[2],data[3],data[4],data[5]==1);
        }
    }
}
