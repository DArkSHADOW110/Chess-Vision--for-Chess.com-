package com.darkshadow.chessvision;

import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/** Compares two bit planes for each 40x40 piece and votes for one style per board. */
final class PieceMatcher {
    private static final String SYMBOLS = ".PNBRQKpnbrqk";
    private static final int WORDS = 25;
    private final long[][][] templates;
    private final int[][] labels;
    private final long[][] previous = new long[64][];
    private final int[][][] costs;
    private final long[] patch = new long[2*WORDS];
    private final int[] margins = new int[52];

    PieceMatcher(InputStream stream) throws IOException {
        try (DataInputStream in = new DataInputStream(new BufferedInputStream(stream))) {
            int styles = in.readUnsignedShort();
            templates = new long[styles][][];
            labels = new int[styles][];
            costs = new int[styles][64][13];
            for (int s=0; s<styles; s++) {
                int count = in.readUnsignedShort();
                templates[s] = new long[count][2*WORDS];
                labels[s] = new int[count];
                for (int t=0; t<count; t++) {
                    labels[s][t] = SYMBOLS.indexOf(in.readUnsignedByte());
                    for (int i=0; i<2*WORDS; i++) templates[s][t][i] = in.readLong();
                }
            }
        }
    }

    private void encode(int[] pixels, int offset) {
        int n = 0;
        for (int y=14; y<=26; y++) {
            int row = offset+y*320;
            margins[n++] = pixels[row+2];
            margins[n++] = pixels[row+3];
            margins[n++] = pixels[row+36];
            margins[n++] = pixels[row+37];
        }
        Arrays.sort(margins);
        int bg = margins[26];
        Arrays.fill(patch,0L);
        for (int y=2; y<38; y++) for (int x=2; x<38; x++) {
            if ((x<7 && y<15) || (x>=29 && y>=29)) continue;
            int pixel = pixels[offset+y*320+x];
            int r = pixel>>16&255, g = pixel>>8&255, b = pixel&255;
            if (Math.max(r,Math.max(g,b))-Math.min(r,Math.min(g,b)) > 18) continue;
            if (Math.abs(r-(bg>>16&255))<10 && Math.abs(g-(bg>>8&255))<10 && Math.abs(b-(bg&255))<10) continue;
            int bit = y*40+x;
            long mask = Long.MIN_VALUE >>> (bit&63);
            patch[bit>>6] |= mask;
            if (r+g+b>=465) patch[WORDS+(bit>>6)] |= mask;
        }
    }

    private void update(int square) {
        if (Arrays.equals(previous[square],patch)) return;
        previous[square] = patch.clone();
        boolean empty = true;
        for (int i=0;i<WORDS;i++) if (patch[i]!=0) { empty=false; break; }
        for (int s=0; s<templates.length; s++) {
            int[] scores = costs[s][square];
            Arrays.fill(scores, Integer.MAX_VALUE);
            if (empty) { scores[0]=0; continue; }
            for (int t=0; t<templates[s].length; t++) {
                long[] ref = templates[s][t];
                int shape=0, light=0;
                for (int k=0;k<WORDS;k++) {
                    shape += Long.bitCount(patch[k]^ref[k]);
                    light += Long.bitCount(patch[k+WORDS]^ref[k+WORDS]);
                }
                int label = labels[s][t];
                scores[label] = Math.min(scores[label],95*shape+145*light);
            }
        }
    }

    char[] read(int[] pixels, boolean whiteBottom) {
        for (int i=0; i<64; i++) {
            encode(pixels, (i/8)*40*320+(i%8)*40);
            update(i);
        }
        int style=0, best=Integer.MAX_VALUE;
        for (int s=0;s<costs.length;s++) {
            int total=0;
            for (int[] scores : costs[s]) {
                int min=Integer.MAX_VALUE;
                for (int score : scores) min=Math.min(min,score);
                total+=min;
            }
            if (total<best) { best=total; style=s; }
        }
        char[] board=new char[64];
        for (int i=0;i<64;i++) {
            int first=Integer.MAX_VALUE, second=Integer.MAX_VALUE, label=0;
            for (int j=0;j<13;j++) {
                int score=costs[style][i][j];
                if (score<first) { second=first; first=score; label=j; }
                else second=Math.min(second,score);
            }
            if (first>53040 || second-first<2040) return null;
            board[whiteBottom ? i : 63-i]=SYMBOLS.charAt(label);
        }
        return board;
    }
}
