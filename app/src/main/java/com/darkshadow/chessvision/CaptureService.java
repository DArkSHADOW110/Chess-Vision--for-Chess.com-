package com.darkshadow.chessvision;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.Image;
import android.media.ImageReader;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.util.Arrays;

public final class CaptureService extends Service {
    private static final String CHANNEL = "screen_capture";
    static volatile boolean running;
    private final Handler main = new Handler(Looper.getMainLooper());
    private HandlerThread worker;
    private MediaProjection projection;
    private VirtualDisplay display;
    private ImageReader images;
    private ImageReader queuedSource;
    private Image queuedImage;
    private BoardReader reader;
    private Bitmap captureBitmap;
    private java.nio.ByteBuffer packedRows;
    private WindowManager windows;
    private WindowManager.LayoutParams layout;
    private LinearLayout popup, options;
    private TextView moveText, detail;
    private MovePreview preview;
    private Button previewToggle;
    private boolean previewExpanded = true;
    private boolean hasPreview;
    private Rect displayedBoard;
    private volatile boolean whiteBottom;
    private volatile int captureGeneration;
    private int frameGeneration = -1, frameWidth, frameHeight;
    private Rect board;
    private BoardPicker picker;
    private volatile boolean picking;
    private Rect selection;
    private boolean manual;
    private char[] lastReadable;
    private int missed;
    private volatile int receivedGeneration = -1;
    private Position tracked;
    private boolean usePopup;
    private String notificationTitle, notificationText;
    private final MediaProjection.Callback callback = new MediaProjection.Callback() {
        @Override public void onStop() { stopSelf(); }
        @Override public void onCapturedContentResize(int width,int height) {
            if (running && display != null) {
                try { configureFrames(width,height); }
                catch (RuntimeException error) { fail(error); }
            }
        }
    };

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null || "stop".equals(intent.getAction())) {
            stopSelf(); return START_NOT_STICKY;
        }
        if ("my_turn".equals(intent.getAction()) || "other_turn".equals(intent.getAction())) {
            if (running) chooseTurn("my_turn".equals(intent.getAction()));
            else stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        try {
            usePopup = intent.getBooleanExtra("popup",true);
            Notification notification = notification("Chess Vision","Screen capture is active",false);
            if (Build.VERSION.SDK_INT >= 29)
                startForeground(1,notification,ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION);
            else startForeground(1,notification);
            Intent consent = Build.VERSION.SDK_INT >= 33
                    ? intent.getParcelableExtra("consent",Intent.class) : intent.getParcelableExtra("consent");
            whiteBottom = intent.getBooleanExtra("white",true);
            windows = getSystemService(WindowManager.class);
            worker = new HandlerThread("chess-capture");
            worker.start();
            projection = getSystemService(MediaProjectionManager.class).getMediaProjection(android.app.Activity.RESULT_OK,consent);
            if (projection == null) throw new IllegalStateException("Screen capture permission expired.");
            projection.registerCallback(callback,main);
            if (usePopup) {
                try { showPopup(); }
                catch (WindowManager.BadTokenException | SecurityException denied) {
                    popup = null;
                    moveText = null;
                    usePopup = false;
                    Toast.makeText(this,"Floating window unavailable. Check notifications.",Toast.LENGTH_LONG).show();
                }
            }
            running = true;
            Rect bounds = displayBounds();
            configureFrames(bounds.width(),bounds.height());
        } catch (RuntimeException error) { fail(error); }
        return START_NOT_STICKY;
    }

    private Notification notification(String title,String message,boolean needsTurn) {
        Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= 26) {
            getSystemService(NotificationManager.class).createNotificationChannel(
                    new NotificationChannel(CHANNEL,"Active screen capture",NotificationManager.IMPORTANCE_LOW));
            builder = new Notification.Builder(this,CHANNEL);
        } else {
            builder = new Notification.Builder(this).setPriority(Notification.PRIORITY_LOW);
        }
        PendingIntent open = PendingIntent.getActivity(this,2,new Intent(this,MainActivity.class),PendingIntent.FLAG_IMMUTABLE);
        builder.setSmallIcon(R.drawable.ic_vision).setContentTitle(title).setContentText(message)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setOnlyAlertOnce(true).setOngoing(true).setContentIntent(open);
        if (needsTurn) {
            builder.addAction(notificationAction(3,"My turn","my_turn"));
            builder.addAction(notificationAction(4,"Opponent","other_turn"));
        }
        return builder.addAction(notificationAction(1,"Stop","stop")).build();
    }

    private Notification.Action notificationAction(int id,String label,String action) {
        PendingIntent intent = PendingIntent.getService(this,id,new Intent(this,CaptureService.class).setAction(action),
                PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Action.Builder(null,label,intent).build();
    }

    private void chooseTurn(boolean mine) {
        new Handler(worker.getLooper()).post(() -> {
            if (running && frameGeneration == captureGeneration && lastReadable != null)
                resolve(lastReadable,mine == whiteBottom);
        });
    }

    private Rect displayBounds() {
        if (Build.VERSION.SDK_INT >= 30) return windows.getMaximumWindowMetrics().getBounds();
        DisplayMetrics metrics = new DisplayMetrics();
        windows.getDefaultDisplay().getRealMetrics(metrics);
        return new Rect(0,0,metrics.widthPixels,metrics.heightPixels);
    }

    @Override public void onConfigurationChanged(Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (!running) return;
        clampPopup();
        if (Build.VERSION.SDK_INT < 34) {
            Rect bounds = displayBounds();
            try { configureFrames(bounds.width(),bounds.height()); }
            catch (RuntimeException error) { fail(error); }
        }
    }

    private void configureFrames(int width,int height) {
        if (width <= 0 || height <= 0) return;
        float scale = Math.min(1f,Math.min(1600f/Math.max(width,height),800f/Math.min(width,height)));
        int w = Math.max(1,Math.round(width*scale)), h = Math.max(1,Math.round(height*scale));
        if (w == frameWidth && h == frameHeight) return;
        if (picker!=null) finishPicker(null);
        frameWidth = w; frameHeight = h;
        int generation = ++captureGeneration;
        if (moveText != null) {
            moveText.setText("Looking for board");
            detail.setText("Reading the updated screen size.");
            hasPreview = false;
            updatePreview();
        }
        ImageReader old = images;
        images = ImageReader.newInstance(w,h,PixelFormat.RGBA_8888,3);
        Handler handler = new Handler(worker.getLooper());
        Runnable[] pending = new Runnable[1];
        images.setOnImageAvailableListener(source -> {
            if (!running || generation != captureGeneration) return;
            Image latest = source.acquireLatestImage();
            if (latest == null) return;
            if (queuedImage != null) queuedImage.close();
            queuedImage = latest;
            queuedSource = source;
            receivedGeneration = generation;
            if (pending[0] != null) return;
            pending[0] = () -> {
                pending[0] = null;
                if (!running || generation != captureGeneration || queuedSource != source) return;
                try (Image captured = queuedImage) {
                    queuedImage = null;
                    queuedSource = null;
                    if (frameGeneration != generation) {
                        frameGeneration = generation;
                        manual=false;
                        selection=null;
                        board = null;
                        lastReadable = null;
                    }
                    if (picking) return;
                    if (reader == null) reader = new BoardReader(getAssets());
                    readFrame(captured);
                } catch (Exception error) {
                    Log.w("ChessVision","Could not analyse capture frame",error);
                    lastReadable=null;
                    board=null;
                    post("Capture unavailable","Stop and start a new capture.");
                }
            };
            handler.postDelayed(pending[0],board == null ? 110 : 65);
        },handler);
        int density = getResources().getDisplayMetrics().densityDpi;
        if (display == null) {
            display = projection.createVirtualDisplay("Chess Vision",w,h,density,
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,images.getSurface(),null,null);
            if (display == null) throw new IllegalStateException("Android did not start the capture display.");
        } else {
            if (old != null) retire(old);
            display.resize(w,h,density);
            display.setSurface(images.getSurface());
        }
        main.postDelayed(() -> {
            if (running && generation == captureGeneration && receivedGeneration != generation)
                present("Waiting for screen","Open your chess board to continue.",false);
        },2500);
    }

    private void retire(ImageReader old) {
        old.setOnImageAvailableListener(null,null);
        new Handler(worker.getLooper()).post(() -> {
            if (queuedSource == old) {
                queuedImage.close();
                queuedImage = null;
                queuedSource = null;
            }
            old.close();
        });
    }

    private void readFrame(Image image) {
        Image.Plane plane = image.getPlanes()[0];
        int width=image.getWidth(), height=image.getHeight();
        int rowBytes=width*4, stride=plane.getRowStride();
        if (plane.getPixelStride()!=4 || stride<rowBytes)
            throw new IllegalStateException("Unexpected RGBA capture layout");
        if (captureBitmap==null || captureBitmap.getWidth()!=width || captureBitmap.getHeight()!=height) {
            if (captureBitmap!=null) captureBitmap.recycle();
            captureBitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888);
            packedRows=null;
        }
        java.nio.ByteBuffer buffer=plane.getBuffer();
        // Some devices omit trailing padding on the last scanline.
        if (stride!=rowBytes) {
            if (packedRows==null) packedRows=java.nio.ByteBuffer.allocateDirect(rowBytes*height);
            packedRows.clear();
            int origin=buffer.position();
            for (int y=0;y<height;y++) {
                int offset=origin+y*stride;
                buffer.limit(offset+rowBytes);
                buffer.position(offset);
                packedRows.put(buffer);
            }
            packedRows.flip();
            buffer=packedRows;
        }
        captureBitmap.copyPixelsFromBuffer(buffer);
        analyse(captureBitmap);
    }
    private void analyse(Bitmap frame) {
        if (selection != null) {
            board=reader.selected(frame,selection);
            selection=null;
        }
        if (board == null) board = reader.detect(frame);
        boolean located=board!=null;
        char[] current = board == null ? null : reader.read(frame,board,whiteBottom);
        if (current == null || (!new Position(current,true,0,-1).valid() && !new Position(current,false,0,-1).valid())) {
            if (++missed >= 2 && !manual) board = null;
            // Opening the notification shade can hide the board in the capture.
            // Keep the last reading available until a new valid position appears.
            if (!usePopup && lastReadable != null) return;
            lastReadable = null;
            post(located ? "Pieces unclear" : "Looking for board",
                    usePopup ? "Tap here → Select board. Keep all squares visible."
                             : "Show the full board with a clear 2D theme.");
            return;
        }
        missed = 0;
        if (Arrays.equals(lastReadable,current)) return;
        lastReadable = current;
        resolve(current,null);
    }

    private void resolve(char[] current,Boolean requested) {
        if (requested != null) {
            Position manual = new Position(current,requested,0,-1);
            if (!manual.valid()) {
                post("Check the turn","Tap here to choose the other side.");
                return;
            }
            tracked = manual;
        } else if (tracked != null) {
            Position continued = tracked.follow(current);
            if (continued == null && !Position.START.equals(new String(current))) {
                post("Resync position","Tap here to confirm whose turn it is.");
                return;
            }
            tracked = continued == null ? new Position(current,true,15,-1) : continued;
        } else {
            tracked = new Position(Position.START.toCharArray(),true,15,-1).follow(current);
        }
        if (tracked == null) {
            Position white = new Position(current,true,0,-1), black = new Position(current,false,0,-1);
            if (white.valid() != black.valid()) tracked = white.valid() ? white : black;
        }
        if (tracked == null) {
            post("Whose turn?","Tap here to join this position.");
        } else if (tracked.white != whiteBottom && !tracked.legal().isEmpty()) {
            post("Opponent’s turn","Watching for the next move.");
        } else {
            post("Analysing…","Checking legal moves.");
            Position.Move move = tracked.best();
            post(move == null ? "Game finished" : move.label(), move == null ? "No legal moves." : pieceLabel(tracked,move),tracked,move);
        }
    }

    private String pieceLabel(Position position,Position.Move move) {
        String[] names = {"", "Pawn","Knight","Bishop","Rook","Queen","King"};
        return names[Position.type(position.cells[move.from])] + " · Suggested move";
    }

    private void post(String title,String message) {
        post(title,message,null,null);
    }

    private void post(String title,String message,Position position,Position.Move move) {
        int generation = frameGeneration;
        boolean white = whiteBottom;
        Rect detected = move != null && board != null ? new Rect(board) : null;
        int width = frameWidth, height = frameHeight;
        main.post(() -> {
            if (!running || picking || captureGeneration != generation) return;
            boolean needsTurn = title.equals("Whose turn?") || title.equals("Resync position") || title.equals("Check the turn");
            if (!usePopup && needsTurn) messageForNotification(title,"Choose whose turn it is.",true);
            else present(title,!usePopup && move != null ? "Last board read · " + message : message,needsTurn);
            if (moveText == null) return;
            boolean wasVisible = hasPreview;
            hasPreview = move != null;
            if (detected != null) {
                Rect screen = displayBounds();
                displayedBoard = new Rect(detected.left*screen.width()/width,detected.top*screen.height()/height,
                        detected.right*screen.width()/width,detected.bottom*screen.height()/height);
            }
            preview.show(position,move,white);
            if (wasVisible != hasPreview) updatePreview();
        });
    }

    private void present(String title,String message,boolean needsTurn) {
        if (moveText != null) {
            if (!title.contentEquals(moveText.getText())) moveText.setText(title);
            if (!message.contentEquals(detail.getText())) detail.setText(message);
        } else {
            messageForNotification(title,message,needsTurn);
        }
    }

    private void messageForNotification(String title,String message,boolean needsTurn) {
        if (title.equals(notificationTitle) && message.equals(notificationText)) return;
        notificationTitle = title;
        notificationText = message;
        getSystemService(NotificationManager.class).notify(1,notification(title,message,needsTurn));
    }

    private void updatePreview() {
        boolean show = hasPreview && previewExpanded && positionPreview();
        preview.setVisibility(show ? android.view.View.VISIBLE : android.view.View.GONE);
        previewToggle.setVisibility(hasPreview && !show ? android.view.View.VISIBLE : android.view.View.GONE);
        popup.post(this::clampPopup);
    }

    private boolean positionPreview() {
        if (displayedBoard == null) return true;
        int oldPreviewHeight = preview.isShown() ? preview.getHeight() : 0;
        int oldToggleHeight = previewToggle.isShown() ? previewToggle.getHeight() : 0;
        int height = popup.getHeight()-oldPreviewHeight-oldToggleHeight+dp(124);
        height = Math.max(dp(184),height);
        int[] location = new int[2];
        popup.getLocationOnScreen(location);
        int x = location[0], y = location[1];
        Rect bounds = displayBounds();
        Rect board = new Rect(displayedBoard);
        board.inset(-dp(6),-dp(6));
        if (!Rect.intersects(board,new Rect(x,y,x+layout.width,y+height))) return true;
        int topOrigin = y-layout.y, leftOrigin = x-layout.x;
        int[][] choices = {{x,board.top-height},{x,board.bottom},
                {board.left-layout.width,y},{board.right,y}};
        for (int[] choice : choices) {
            if (choice[0] < leftOrigin || choice[1] < topOrigin || choice[0]+layout.width > bounds.width()
                    || choice[1]+height > bounds.height()-dp(32)) continue;
            layout.x = choice[0]-leftOrigin;
            layout.y = choice[1]-topOrigin;
            windows.updateViewLayout(popup,layout);
            return true;
        }
        return false;
    }

    private void startPicker() {
        if (picker!=null || !running) return;
        picking=true;
        options.setVisibility(android.view.View.GONE);
        popup.setVisibility(android.view.View.INVISIBLE);
        picker=new BoardPicker(this,this::finishPicker);
        WindowManager.LayoutParams params=new WindowManager.LayoutParams(-1,-1,layout.type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);
        try {
            windows.addView(picker,params);
            BoardPicker active=picker;
            main.postDelayed(() -> { if (picker==active) finishPicker(null); },30000);
        } catch (RuntimeException error) {
            finishPicker(null);
            Toast.makeText(this,"Cannot open board selection.",Toast.LENGTH_SHORT).show();
        }
    }

    private void finishPicker(Rect area) {
        if (picker==null) return;
        if (picker.isAttachedToWindow()) windows.removeViewImmediate(picker);
        picker=null;
        popup.setVisibility(android.view.View.VISIBLE);
        Rect screen=displayBounds();
        Rect crop=null;
        if (area!=null && area.intersect(0,0,screen.width(),screen.height())) {
            crop=new Rect(Math.round(area.left*frameWidth/(float)screen.width()),
                    Math.round(area.top*frameHeight/(float)screen.height()),
                    Math.round(area.right*frameWidth/(float)screen.width()),
                    Math.round(area.bottom*frameHeight/(float)screen.height()));
            if (Math.min(crop.width(),crop.height())<96 ||
                    Math.abs(crop.width()-crop.height())>crop.width()/8) {
                Toast.makeText(this,"Select a square around all 64 squares.",Toast.LENGTH_SHORT).show();
                crop=null;
            }
        }
        final Rect chosen=crop;
        final int generation=captureGeneration;
        new Handler(worker.getLooper()).post(() -> {
            if (chosen!=null && generation==captureGeneration) {
                selection=chosen;
                manual=true;
                board=null;
                lastReadable=null;
                tracked=null;
                missed=0;
            }
            picking=false;
        });
        if (chosen!=null) {
            hasPreview=false;
            updatePreview();
            present("Reading board","Move this popup clear of the board.",false);
            layout.y=0;
            clampPopup();
        }
    }

    private void showPopup() {
        popup = new LinearLayout(this);
        popup.setOrientation(LinearLayout.VERTICAL);
        popup.setBackground(MainActivity.shape(this,MainActivity.PANEL,19));
        popup.setElevation(dp(8));
        popup.setPadding(dp(12),dp(6),dp(7),dp(8));
        LinearLayout row = new LinearLayout(this);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        moveText = MainActivity.text(this,"Looking for board",18,MainActivity.MINT,true);
        detail = MainActivity.text(this,"Open your chess board.",12,MainActivity.MUTED,false);
        copy.addView(moveText); copy.addView(detail);
        row.addView(copy,new LinearLayout.LayoutParams(0,-2,1));
        Button close = MainActivity.button(this,"×",false);
        close.setContentDescription("Stop capture");
        close.setOnClickListener(view -> stopSelf());
        row.addView(close,new LinearLayout.LayoutParams(dp(46),dp(46)));
        popup.addView(row);
        options = new LinearLayout(this);
        options.setVisibility(android.view.View.GONE);
        options.setOrientation(LinearLayout.VERTICAL);
        LinearLayout turns=new LinearLayout(this);
        options.addView(turns);
        for (boolean mine : new boolean[]{true,false}) {
            Button choice = MainActivity.button(this,mine ? "My turn" : "Opponent",false);
            choice.setOnClickListener(view -> {
                chooseTurn(mine);
                options.setVisibility(android.view.View.GONE);
            });
            turns.addView(choice,new LinearLayout.LayoutParams(0,dp(46),1));
        }
        Button select=MainActivity.button(this,"Select board",false);
        select.setOnClickListener(view -> startPicker());
        options.addView(select,new LinearLayout.LayoutParams(-1,dp(46)));
        popup.addView(options);
        preview = new MovePreview(this);
        preview.setVisibility(android.view.View.GONE);
        LinearLayout.LayoutParams boardSize = new LinearLayout.LayoutParams(dp(120),dp(120));
        boardSize.gravity = Gravity.CENTER_HORIZONTAL;
        boardSize.topMargin = dp(4);
        popup.addView(preview,boardSize);
        preview.setOnClickListener(view -> { previewExpanded = false; updatePreview(); });
        previewToggle = MainActivity.button(this,"Show mini board",false);
        previewToggle.setVisibility(android.view.View.GONE);
        popup.addView(previewToggle,new LinearLayout.LayoutParams(-1,dp(44)));
        previewToggle.setOnClickListener(view -> { previewExpanded = true; updatePreview(); });
        int type = Build.VERSION.SDK_INT >= 26 ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        layout = new WindowManager.LayoutParams(popupWidth(),-2,type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);
        layout.gravity = Gravity.TOP | Gravity.LEFT;
        layout.x = dp(12); layout.y = dp(64);
        copy.setOnClickListener(view -> {
            options.setVisibility(options.getVisibility() == android.view.View.VISIBLE ? android.view.View.GONE : android.view.View.VISIBLE);
            popup.post(this::clampPopup);
        });
        copy.setOnTouchListener(new android.view.View.OnTouchListener() {
            float x,y;
            int left,top;
            boolean dragged;
            @Override public boolean onTouch(android.view.View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        x=event.getRawX(); y=event.getRawY(); left=layout.x; top=layout.y; dragged=false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx=(int)(event.getRawX()-x), dy=(int)(event.getRawY()-y);
                        dragged |= Math.abs(dx)+Math.abs(dy)>dp(8);
                        if (dragged) { layout.x=left+dx; layout.y=top+dy; clampPopup(); }
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!dragged) view.performClick();
                        return true;
                    default: return true;
                }
            }
        });
        windows.addView(popup,layout);
    }

    private int dp(int n) { return MainActivity.dp(this,n); }

    private int popupWidth() { return Math.min(dp(255),displayBounds().width()-dp(16)); }

    private void clampPopup() {
        if (popup == null || !popup.isAttachedToWindow()) return;
        Rect bounds = displayBounds();
        layout.width = popupWidth();
        layout.x=Math.max(0,Math.min(layout.x,bounds.width()-layout.width));
        layout.y=Math.max(0,Math.min(layout.y,bounds.height()-popup.getHeight()-dp(48)));
        windows.updateViewLayout(popup,layout);
    }

    private void fail(Exception error) {
        Log.e("ChessVision","Screen capture failed",error);
        Toast.makeText(this,"Could not start screen capture. Check permissions and try again.",Toast.LENGTH_LONG).show();
        stopSelf();
    }

    @Override public void onDestroy() {
        running = false;
        captureGeneration++;
        if (picker!=null && picker.isAttachedToWindow()) windows.removeViewImmediate(picker);
        picker=null;
        if (popup != null && popup.isAttachedToWindow()) windows.removeViewImmediate(popup);
        if (display != null) display.release();
        if (images != null) retire(images);
        if (projection != null) {
            projection.unregisterCallback(callback);
            projection.stop();
        }
        if (worker != null) worker.quitSafely();
        if (Build.VERSION.SDK_INT >= 24) stopForeground(STOP_FOREGROUND_REMOVE);
        else stopForeground(true);
        super.onDestroy();
    }
}



