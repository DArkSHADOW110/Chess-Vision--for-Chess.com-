package com.darkshadow.chessvision;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.view.View;

final class MovePreview extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Typeface pieces = Typeface.create("serif",Typeface.NORMAL);
    private Position position;
    private Position.Move move;
    private boolean whiteBottom;

    MovePreview(Context context) { super(context); }

    void show(Position board,Position.Move suggestion,boolean whiteAtBottom) {
        position = board;
        move = suggestion;
        whiteBottom = whiteAtBottom;
        setContentDescription(suggestion == null ? null : "Move " + suggestion.label() + ". Tap to hide the mini board.");
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (position == null || move == null) return;
        float size = Math.min(getWidth(),getHeight());
        float step = size/8f;
        int from = displaySquare(move.from), to = displaySquare(move.to);
        for (int index = 0; index < 64; index++) {
            int row = index/8, col = index%8;
            paint.setColor(index == from ? 0xffedbe59 : index == to ? 0xff71dfd2
                    : (row+col)%2 == 0 ? 0xffd8e5db : 0xff658b82);
            canvas.drawRect(col*step,row*step,(col+1)*step,(row+1)*step,paint);
            char piece = position.cells[displaySquare(index)];
            if (piece == '.') continue;
            paint.setTypeface(pieces);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(step*.86f);
            String symbol = String.valueOf(" ♟♞♝♜♛♚".charAt(Position.type(piece)));
            float y = (row+.5f)*step-(paint.ascent()+paint.descent())/2;
            if (Position.color(piece)) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(step*.09f);
                paint.setColor(0xff223535);
                canvas.drawText(symbol,(col+.5f)*step,y,paint);
                paint.setStyle(Paint.Style.FILL);
            }
            paint.setColor(Position.color(piece) ? 0xfffffef5 : 0xff182222);
            canvas.drawText(symbol,(col+.5f)*step,y,paint);
        }
        drawArrow(canvas,step,from,to);
    }

    private int displaySquare(int square) { return whiteBottom ? square : 63-square; }

    private void drawArrow(Canvas canvas,float step,int from,int to) {
        float x = (from%8+.5f)*step, y = (from/8+.5f)*step;
        float targetX = (to%8+.5f)*step, targetY = (to/8+.5f)*step;
        float length = (float)Math.hypot(targetX-x,targetY-y);
        float dx = (targetX-x)/length, dy = (targetY-y)/length;
        float tipX = targetX-dx*step*.15f, tipY = targetY-dy*step*.15f;
        float baseX = tipX-dx*step*.46f, baseY = tipY-dy*step*.46f;
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeWidth(step*.18f);
        paint.setColor(0xdb0c534e);
        canvas.drawLine(x+dx*step*.25f,y+dy*step*.25f,baseX,baseY,paint);
        Path tip = new Path();
        tip.moveTo(tipX,tipY);
        tip.lineTo(baseX-dy*step*.23f,baseY+dx*step*.23f);
        tip.lineTo(baseX+dy*step*.23f,baseY-dx*step*.23f);
        tip.close();
        canvas.drawPath(tip,paint);
    }
}
