package com.darkshadow.chessvision;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

final class BoardReader {
    private final PieceMatcher matcher;
    private final Bitmap scaled = Bitmap.createBitmap(320,320,Bitmap.Config.ARGB_8888);
    private final Canvas canvas = new Canvas(scaled);
    private final Paint filter = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Rect target = new Rect(0,0,320,320);
    private final int[] samples = new int[320*320];

    BoardReader(AssetManager assets) throws IOException { this(assets.open("styles.bin")); }
    BoardReader(InputStream stream) throws IOException { matcher = new PieceMatcher(stream); }

    char[] read(Bitmap bitmap, Rect box, boolean whiteBottom) {
        canvas.drawBitmap(bitmap,box,target,filter);
        scaled.getPixels(samples,0,320,0,0,320,320);
        return matcher.read(samples,whiteBottom);
    }
    private int[] data;

    private int[] pixels(Bitmap bitmap) {
        int count=bitmap.getWidth()*bitmap.getHeight();
        if (data==null || data.length!=count) data=new int[count];
        bitmap.getPixels(data, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
        return data;
    }

    private static int distance(int a, int b) {
        return Math.max(Math.abs((a>>16&255)-(b>>16&255)),
                Math.max(Math.abs((a>>8&255)-(b>>8&255)), Math.abs((a&255)-(b&255))));
    }

    private static final class Run {
        final int start, end, color;
        Run(int start, int end, int color) {
            this.start = start; this.end = end; this.color = color;
        }
    }

    private List<Run> runs(int[] data, int offset, int stride, int length) {
        List<Run> result = new ArrayList<>();
        int start = 0, color = data[offset];
        for (int i = 1; i <= length; i++) {
            if (i < length && distance(color, data[offset+i*stride]) <= 10) continue;
            if (i-start > 3) result.add(new Run(start, i, color));
            start = i;
            if (i < length) color = data[offset+i*stride];
        }
        return result;
    }

    private boolean alternating(List<Run> runs, int index) {
        Run first = runs.get(index), second = runs.get(index+1);
        if (distance(first.color, second.color) < 24) return false;
        float step = (runs.get(index+7).end-first.start)/8f;
        if (step < 12) return false;
        int exceptions = 0;
        for (int i = 0; i < 8; i++) {
            Run run = runs.get(index+i);
            if (Math.abs(run.end-run.start-step) > Math.max(3, step*.13)) return false;
            if (distance(run.color, i%2 == 0 ? first.color : second.color) > 20 && ++exceptions > 2) return false;
        }
        return true;
    }

    Rect detect(Bitmap frame) {
        int width = frame.getWidth(), height = frame.getHeight();
        int[] data = pixels(frame);
        java.util.HashSet<Long> checked = new java.util.HashSet<>();
        for (int y = 0; y < height; y += width < 520 ? 1 : 3) {
            List<Run> row = runs(data, y*width, 1, width);
            for (int i = 0; i+7 < row.size(); i++) {
                if (!alternating(row, i)) continue;
                int left = row.get(i).start, right = row.get(i+7).end, size = right-left;
                long key = ((long)left<<32) | right;
                if (!checked.add(key ^ ((long)row.get(i).color << 12))) continue;
                for (float margin : new float[]{.92f,.08f,.96f,.04f}) {
                    for (int file = 0; file < 8; file++) {
                        int x = left+(int)((file+margin)*size/8);
                        List<Run> column = runs(data, x, width, height);
                        for (int j = 0; j+7 < column.size(); j++) {
                            int top = column.get(j).start, bottom = column.get(j+7).end;
                            if (y+2 < top || y-2 >= bottom || Math.abs(bottom-top-size) > 5 || !alternating(column,j)) continue;
                            int[] hits = new int[2];
                            for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) {
                                int sample = data[(top+(int)((r+.08)*(bottom-top)/8))*width+left+(int)((c+.92)*size/8)];
                                for (int p = 0; p < 2; p++) if (distance(sample, row.get(i+(r+c+p)%2).color) <= 20) hits[p]++;
                            }
                            if (Math.max(hits[0], hits[1]) >= 45) return refine(data,width,height,left,top,right,bottom);
                        }
                    }
                }
                // A piece can interrupt every vertical run. Locate the top by
                // testing the alternating colours along the eight file margins.
                for (int top=Math.max(0,y-size+1);top<=Math.min(y,height-size);top++) {
                    int count=0;
                    int parity=(Math.max(0,y-top)*8/size)&1;
                    for (int r=0;r<8;r++) {
                        int hits=0;
                        int line=(top+(int)((r+.08)*size/8))*width;
                        for (int c=0;c<8;c++) {
                            int sample=data[line+left+(int)((c+.92)*size/8)];
                            if (distance(sample,row.get(i+((r+c+parity)&1)).color)<=20) hits++;
                        }
                        if (hits<4) break;
                        count+=hits;
                        if (r==7 && count>=50) {
                            int guess=top;
                            int best=0;
                            for (int start=top;start<=Math.min(top+size/8,height-size);start++) {
                                int score=0;
                                for (int k=1;k<=7;k++) {
                                    int edge=(start+Math.round(k*size/8f))*width;
                                    for (int x=left;x<right;x+=5)
                                        score+=Math.min(90,distance(data[edge+x],data[edge+x-width]));
                                }
                                if (score>best) { best=score; guess=start; }
                            }
                            if (best>size*8) return refine(data,width,height,left,guess,right,guess+size);
                        }
                    }
                }
            }
        }
        return null;
    }

    private Rect refine(int[] pixels,int width,int height,int left,int top,int right,int bottom) {
        Rect result=new Rect(left,top,right,bottom);
        // Least-squares line through the nine projected seams.
        for (int axis=0;axis<2;axis++) {
            int stride=axis==0 ? 1 : width, cross=axis==0 ? width : 1;
            int size=axis==0 ? right-left : bottom-top;
            int span=axis==0 ? bottom-top : right-left;
            int sum=0, slope=0;
            for (int k=0;k<=8;k++) {
                int center=Math.round(k*size/8f), pos=center, peak=0;
                int radius=Math.max(3,size/110);
                for (int p=center-radius;p<=center+radius;p++) {
                    int coordinate=(axis==0 ? left : top)+p;
                    if (coordinate<=0 || coordinate>=(axis==0 ? width : height)) continue;
                    int score=0;
                    for (int j=0;j<span;j+=3) {
                        int at=top*width+left+p*stride+j*cross;
                        score+=Math.min(90,distance(pixels[at],pixels[at-stride]));
                    }
                    if (score>peak) { peak=score; pos=p; }
                }
                sum+=pos;
                slope+=(k-4)*pos;
            }
            int start=Math.round(sum/9f-slope/15f), end=Math.round(sum/9f+slope/15f);
            if (axis==0) {
                result.left=Math.max(0,left+start);
                result.right=Math.min(width,left+end);
            } else {
                result.top=Math.max(0,top+start);
                result.bottom=Math.min(height,top+end);
            }
        }
        // The projection is square. A one-pixel pitch discrepancy is most
        // visible on small boards, where it can change a piece outline.
        int side=Math.min(Math.min(width,height),Math.max(result.width(),result.height()));
        int x=Math.max(0,Math.min(width-side,Math.round(result.exactCenterX()-side*.5f)));
        int y=Math.max(0,Math.min(height-side,Math.round(result.exactCenterY()-side*.5f)));
        return new Rect(x,y,x+side,y+side);
    }
}




