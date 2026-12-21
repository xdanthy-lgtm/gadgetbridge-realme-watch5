// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

/** Geometry for the Watch 5 application-icon canvas. No resampling until the final draw. */
final class WatchPreview {
    static int[] visible(int[] pixels, int w, int h) {
        int left=w, top=h, right=-1, bottom=-1;
        if (pixels!=null) {
            for (int i=0;i<pixels.length;i++) {
                if ((pixels[i]>>>24)==0) continue;
                int x=i%w, y=i/w;
                left=Math.min(left,x);
                right=Math.max(right,x);
                top=Math.min(top,y);
                bottom=Math.max(bottom,y);
            }
        }
        if (right<left || bottom<top) return new int[]{0,0,w,h};
        return new int[]{left,top,right+1,bottom+1};
    }

    static float[] place(int w,int h,int width,int height,boolean fill) {
        float sx=(float)width/w, sy=(float)height/h;
        float scale=fill?Math.max(sx,sy):Math.min(sx,sy);
        float x=(width-w*scale)/2, y=(height-h*scale)/2;
        return new float[]{x,y,width-x,height-y};
    }
}
