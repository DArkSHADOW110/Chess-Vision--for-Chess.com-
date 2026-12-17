package com.darkshadow.chessvision;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Rect;
import java.io.File;
import java.io.FileInputStream;
import java.util.Arrays;

public final class ReaderCheck {
    public static void main(String[] args) throws Exception {
        File fixtures = new File(args[0]);
        BoardReader reader = new BoardReader(new FileInputStream(new File(fixtures,"styles.bin")));
        int exact=0, wrong=0, unclear=0, missed=0;
        long cached=0;
        for (File file : fixtures.listFiles()) {
            String name=file.getName();
            if (!name.endsWith(".png")) continue;
            String truth=name.equals("original.png") ? Position.START :
                    "r.bqk..r.pppbpppp.n..n......p...B...P........N..PPPP.PPPRNBQ.RK.";
            Bitmap bitmap=BitmapFactory.decodeFile(file.getPath());
            Rect box=reader.detect(bitmap);
            if (box==null) { System.out.println("Miss "+name); missed++; continue; }
            boolean white=!name.endsWith("-black.png");
            char[] board=reader.read(bitmap,box,white);
            if (board==null) { unclear++; System.out.println("Unclear "+name+" "+box); }
            else if (!truth.equals(new String(board))) { wrong++; System.out.println("Mismatch "+name+" "+new String(board)); }
            else exact++;
            long start=System.nanoTime();
            if (!Arrays.equals(board,reader.read(bitmap,box,white))) throw new AssertionError("Cache mismatch");
            cached+=System.nanoTime()-start;
            bitmap.recycle();
        }
        System.out.println("Exact "+exact+" wrong "+wrong+" unclear "+unclear+" missed "+missed+
                " mean cached ms "+cached/1e6/Math.max(1,exact+wrong+unclear));
        if (wrong>0 || missed>0 || exact<35) throw new AssertionError("Reader regression");
    }
}
