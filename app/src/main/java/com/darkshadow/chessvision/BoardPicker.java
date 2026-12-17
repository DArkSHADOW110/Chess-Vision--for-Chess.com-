package com.darkshadow.chessvision;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.MotionEvent;
import android.view.View;

/** Temporary touch layer. Report screen coordinates including the status-bar offset. */
final class BoardPicker extends View {
    interface Listener { void finish(Rect selection); }
    private final Listener listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect selection = new Rect();
    private final float dp;
    private int startX, startY;

    BoardPicker(Context context, Listener listener) {
        super(context);
        this.listener=listener;
        dp=getResources().getDisplayMetrics().density;
        setBackgroundColor(0x30000000);
        setContentDescription("Drag across the board from corner to corner. For a full-width board tap its centre. Tap the banner to cancel.");
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xf0101c1d);
        canvas.drawRect(0,0,getWidth(),58*dp,paint);
        paint.setColor(0xff92f1c5);
        paint.setTextSize(15*dp);
        paint.setTextAlign(Paint.Align.CENTER);
        canvas.drawText("Drag across all 64 squares",getWidth()/2f,23*dp,paint);
        paint.setTextSize(12*dp);
        canvas.drawText("Full width? Tap board centre  ·  Tap here to cancel",getWidth()/2f,44*dp,paint);
        if (selection.isEmpty()) return;
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2*dp);
        canvas.drawRect(selection,paint);
        paint.setStrokeWidth(dp);
        paint.setColor(0xaa92f1c5);
        for (int i=1;i<8;i++) {
            float x=selection.left+i*selection.width()/8f, y=selection.top+i*selection.height()/8f;
            canvas.drawLine(x,selection.top,x,selection.bottom,paint);
            canvas.drawLine(selection.left,y,selection.right,y,paint);
        }
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        int x=Math.max(0,Math.min(getWidth(),Math.round(event.getX())));
        int y=Math.max(0,Math.min(getHeight(),Math.round(event.getY())));
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                startX=x; startY=y; break;
            case MotionEvent.ACTION_MOVE:
            case MotionEvent.ACTION_UP:
                selection.set(Math.min(startX,x),Math.min(startY,y),Math.max(startX,x),Math.max(startY,y));
                invalidate();
                if (event.getActionMasked()==MotionEvent.ACTION_UP) {
                    int[] origin=new int[2];
                    getLocationOnScreen(origin);
                    if (Math.abs(x-startX)<8*dp && Math.abs(y-startY)<8*dp &&
                            y>58*dp && getHeight()>=getWidth()) {
                        int top=Math.max(0,Math.min(getHeight()-getWidth(),y-getWidth()/2));
                        selection.set(0,top,getWidth(),top+getWidth());
                    }
                    selection.offset(origin[0],origin[1]);
                    listener.finish(Math.min(selection.width(),selection.height())>=80*dp ? selection : null);
                }
                break;
            case MotionEvent.ACTION_CANCEL:
                listener.finish(null); break;
        }
        return true;
    }
}

