package com.darkshadow.chessvision;

import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

final class BoardReader {
    private static final int PATCH = 40;
    private final List<Template> templates = new ArrayList<>();

    private static final class Template {
        final char piece;
        final int[] pixels;
        Template(char piece, int[] pixels) { this.piece = piece; this.pixels = pixels; }
    }

    BoardReader(AssetManager assets) throws IOException {
        java.util.Set<Character> labels = new java.util.HashSet<>();
        for (String file : assets.list("theme")) {
            if (!file.endsWith(".png")) continue;
            String[] parts = file.split("_");
            char piece = '.';
            if (!parts[0].equals("empty")) {
                int index = java.util.Arrays.asList("", "pawn","knight","bishop","rook","queen","king").indexOf(parts[1]);
                piece = Position.TYPES.charAt(index);
                if (parts[0].equals("white")) piece = Character.toUpperCase(piece);
            }
            try (InputStream input = assets.open("theme/" + file)) {
                Bitmap template = BitmapFactory.decodeStream(input);
                int[] data = pixels(template);
                for (int i = 0; i < data.length; i++) data[i] &= 255;
                templates.add(new Template(piece, data));
                labels.add(piece);
                template.recycle();
            }
        }
        if (labels.size() != 13)
            throw new IOException("Board template assets are incomplete.");
    }

    private static int[] pixels(Bitmap bitmap) {
        int[] data = new int[bitmap.getWidth()*bitmap.getHeight()];
        bitmap.getPixels(data, 0, bitmap.getWidth(), 0, 0, bitmap.getWidth(), bitmap.getHeight());
        return data;
    }

    private static int distance(int a, int b) {
        return Math.max(Math.abs((a>>16&255)-(b>>16&255)),
                Math.max(Math.abs((a>>8&255)-(b>>8&255)), Math.abs((a&255)-(b&255))));
    }

    char[] read(Bitmap bitmap, Rect box, boolean whiteBottom) {
        char[] board = new char[64];
        int threshold = (int)(0.145*255*PATCH*PATCH), margin = (int)(0.005*255*PATCH*PATCH);
        for (int row = 0; row < 8; row++) {
            for (int col = 0; col < 8; col++) {
                int x = box.left+Math.round(col*box.width()/8f), y = box.top+Math.round(row*box.height()/8f);
                int right = box.left+Math.round((col+1)*box.width()/8f);
                int bottom = box.top+Math.round((row+1)*box.height()/8f);
                Bitmap tile = Bitmap.createBitmap(bitmap, x, y, right-x, bottom-y);
                Bitmap scaled = Bitmap.createScaledBitmap(tile, PATCH, PATCH, true);
                int[] feature = pixels(scaled);
                if (scaled != tile) scaled.recycle();
                tile.recycle();
                int bg = feature[20*PATCH+2];
                for (int i = 0; i < feature.length; i++) {
                    int tx = i%PATCH, ty = i/PATCH, pixel = feature[i];
                    int r = pixel>>16&255, g = pixel>>8&255, b = pixel&255;
                    boolean masked = tx < 2 || tx > 37 || ty < 2 || ty > 37
                            || (tx < 7 && ty < 15) || (tx > 29 && ty > 29);
                    int spread = Math.max(r, Math.max(g,b))-Math.min(r, Math.min(g,b));
                    feature[i] = masked || spread > 18 || distance(pixel,bg) < 10 ? 0 : (r+g+b < 465 ? 95 : 240);
                }
                int[] scores = new int[128];
                java.util.Arrays.fill(scores, Integer.MAX_VALUE);
                for (Template t : templates) {
                    int error = 0;
                    for (int i = 0; i < feature.length; i++) error += Math.abs(feature[i]-t.pixels[i]);
                    scores[t.piece] = Math.min(scores[t.piece], error);
                }
                char best = '.';
                int first = Integer.MAX_VALUE, second = Integer.MAX_VALUE;
                for (char c : ".PNBRQKpnbrqk".toCharArray()) {
                    int score = scores[c];
                    if (score < first) { second = first; first = score; best = c; }
                    else second = Math.min(second, score);
                }
                if (first > threshold || second-first < margin) return null;
                int index = row*8+col;
                board[whiteBottom ? index : 63-index] = best;
            }
        }
        return board;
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
        for (int i = 0; i < 8; i++) {
            Run run = runs.get(index+i);
            if (Math.abs(run.end-run.start-step) > Math.max(3, step*.1)
                    || distance(run.color, i%2 == 0 ? first.color : second.color) > 20) return false;
        }
        return true;
    }

    Rect detect(Bitmap frame) {
        int width = frame.getWidth(), height = frame.getHeight();
        int[] data = pixels(frame);
        java.util.HashSet<Long> checked = new java.util.HashSet<>();
        for (int y = 0; y < height; y += 4) {
            List<Run> row = runs(data, y*width, 1, width);
            for (int i = 0; i+7 < row.size(); i++) {
                if (!alternating(row, i)) continue;
                int left = row.get(i).start, right = row.get(i+7).end, size = right-left;
                long key = ((long)left<<32) | right;
                if (!checked.add(key)) continue;
                for (float margin : new float[]{.92f,.08f}) {
                    for (int file = 0; file < 8; file++) {
                        int x = left+(int)((file+margin)*size/8);
                        List<Run> column = runs(data, x, width, height);
                        for (int j = 0; j+7 < column.size(); j++) {
                            int top = column.get(j).start, bottom = column.get(j+7).end;
                            if (y < top || y >= bottom || Math.abs(bottom-top-size) > 5 || !alternating(column,j)) continue;
                            int[] hits = new int[2];
                            for (int r = 0; r < 8; r++) for (int c = 0; c < 8; c++) {
                                int sample = data[(top+(int)((r+.08)*(bottom-top)/8))*width+left+(int)((c+.92)*size/8)];
                                for (int p = 0; p < 2; p++) if (distance(sample, row.get(i+(r+c+p)%2).color) <= 20) hits[p]++;
                            }
                            if (Math.max(hits[0], hits[1]) >= 45) return new Rect(left,top,right,bottom);
                        }
                    }
                }
            }
        }
        return null;
    }
}
