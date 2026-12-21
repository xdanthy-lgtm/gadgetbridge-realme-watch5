package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;
import java.util.Arrays;
class PreviewCheck {
 static void check(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args){
    int[] px=new int[200*100];
    check(Arrays.equals(WatchPreview.visible(px,200,100),new int[]{0,0,200,100}));
    px[25*200+75]=0x01000000;
    px[74*200+124]=0xffffffff;
    check(Arrays.equals(WatchPreview.visible(px,200,100),new int[]{75,25,125,75}));
    check(Arrays.equals(WatchPreview.visible(null,160,90),new int[]{0,0,160,90}));
    for(int w=1;w<=256;w++)for(int h=1;h<=256;h++)for(boolean fill:new boolean[]{true,false}){
      float[] f=WatchPreview.place(w,h,60,60,fill);
      check(Math.abs(f[0]+f[2]-60)<.001f && Math.abs(f[1]+f[3]-60)<.001f);
      check(fill ? f[0]<=.001f&&f[1]<=.001f : f[0]>=-.001f&&f[1]>=-.001f);
      check(Math.abs((f[2]-f[0])*h-(f[3]-f[1])*w)<.01f);
    }
    System.out.println("131072 placements + 3 bounds OK");
 }
}
