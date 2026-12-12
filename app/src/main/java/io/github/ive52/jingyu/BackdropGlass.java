package io.github.ive52.jingyu;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.drawable.Drawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

/** Samples only the wallpaper and scrolling content beneath one floating control. */
final class BackdropGlass extends Drawable {
    private final View target, background, content;
    private final boolean dark;
    private final float radius;
    private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG|Paint.FILTER_BITMAP_FLAG);
    private final int[] targetLocation=new int[2], location=new int[2];
    private final RectF frame=new RectF();
    private final Path clip=new Path();
    private final Runnable update=this::invalidateSelf;
    private Bitmap sample;
    private Canvas sampleCanvas;
    private int[] pixels, scratch;
    private long lastSample;
    private boolean dirty=true, illuminated;
    private float lightX=.45f,lightY=.08f;
    private int tint;

    BackdropGlass(View target,View background,View content,boolean dark,int corner) {
        this.target=target;
        this.background=background;
        this.content=content;
        this.dark=dark;
        radius=corner*target.getResources().getDisplayMetrics().density;
        setTransparency(50);
    }

    void setTransparency(int value) {
        float level = Math.max(0, Math.min(100, value)) / 100f;
        float opacity = .97f - (dark ? .78f : .85f) * level;
        tint = (Math.round(opacity * 255f) << 24) | (dark ? 0x102632 : 0xe6f5fa);
        invalidateSelf();
    }

    void backdropChanged() {
        if(dirty) return;
        dirty=true;
        target.removeCallbacks(update);
        target.postDelayed(update,Math.max(0,42-(SystemClock.uptimeMillis()-lastSample)));
    }

    void point(MotionEvent event) {
        if(!android.animation.ValueAnimator.areAnimatorsEnabled() ||
           target.getWidth()==0 || target.getHeight()==0) return;
        target.getLocationOnScreen(targetLocation);
        float x=(event.getRawX()-targetLocation[0])/target.getWidth();
        float y=(event.getRawY()-targetLocation[1])/target.getHeight();
        int action=event.getActionMasked();
        boolean inside=x>=0 && x<=1 && y>=0 && y<=1 &&
            action!=MotionEvent.ACTION_UP && action!=MotionEvent.ACTION_CANCEL &&
            action!=MotionEvent.ACTION_HOVER_EXIT;
        if(!inside&&!illuminated) return;
        illuminated=inside;
        if(inside){lightX=x;lightY=y;}
        invalidateSelf();
    }

    @Override protected void onBoundsChange(Rect bounds) {
        frame.set(bounds);
        clip.reset();
        clip.addRoundRect(frame,radius,radius,Path.Direction.CW);
        dirty=true;
    }

    @Override public void draw(Canvas canvas) {
        if(frame.isEmpty()) return;
        if(dirty) readBackdrop();
        int saved=canvas.save();
        canvas.clipPath(clip);
        paint.setShader(null);
        paint.setColor(Color.WHITE);
        if(sample!=null) canvas.drawBitmap(sample,null,frame,paint);
        float x=frame.left+lightX*frame.width();
        float y=frame.top+lightY*frame.height();
        paint.setColor(tint);
        canvas.drawRect(frame,paint);
        int glint=dark ? (illuminated?0x558dd5f2:0x2799e1f8) : (illuminated?0xcfffffff:0x85ffffff);
        paint.setShader(new RadialGradient(x,y,Math.max(radius*2.7f,frame.height()*1.1f),glint,glint&0x00ffffff,Shader.TileMode.CLAMP));
        canvas.drawRect(frame,paint);
        int reflection=dark?0x278dcee2:0x92ffffff;
        paint.setShader(new LinearGradient(frame.left,frame.top,frame.left,frame.top+frame.height()*.35f,
            reflection,reflection&0x00ffffff,Shader.TileMode.CLAMP));
        canvas.drawRect(frame,paint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(1f,target.getResources().getDisplayMetrics().density*.7f));
        int shine=dark?0x88c0ebfa:Color.WHITE;
        int shade=dark?0x26638397:0x607a8d98;
        paint.setShader(new LinearGradient(x,frame.top,x+frame.height(),frame.bottom,
            new int[]{shine,shade,shine},new float[]{0,.55f,1},Shader.TileMode.CLAMP));
        canvas.drawRoundRect(frame,radius,radius,paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setShader(null);
        canvas.restoreToCount(saved);
    }

    private void readBackdrop() {
        if(!target.isLaidOut() || !background.isLaidOut() || (content!=null && !content.isLaidOut())) return;
        dirty=false;
        lastSample=SystemClock.uptimeMillis();
        float scale=Math.min(.23f,Math.min(190f/frame.width(),180f/frame.height()));
        int w=Math.max(1,Math.round(frame.width()*scale));
        int h=Math.max(1,Math.round(frame.height()*scale));
        if(sample==null || sample.getWidth()!=w || sample.getHeight()!=h) {
            sample=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888);
            sampleCanvas=new Canvas(sample);
            pixels=new int[w*h];scratch=new int[w*h];
        }
        target.getLocationOnScreen(targetLocation);
        sample.eraseColor(dark?0xff162632:0xffdcecf3);
        int save=sampleCanvas.save();
        try {
            sampleCanvas.scale(w/frame.width(),h/frame.height());
            drawLayer(background,false);
            if(content!=null) drawLayer(content,true);
        } catch(IllegalArgumentException ignored) {
            // A platform hardware-only attachment can fall back to the same tint.
            sample.eraseColor(dark?0xff162632:0xffdcecf3);
        } finally {
            sampleCanvas.restoreToCount(save);
        }
        sample.getPixels(pixels,0,w,0,0,w,h);
        int step=Math.max(2,Math.round(radius*scale*.65f));
        blur(pixels,scratch,w,h,step,true);
        blur(scratch,pixels,w,h,step,false);
        sample.setPixels(pixels,0,w,0,0,w,h);
    }

    private void drawLayer(View view,boolean children) {
        view.getLocationOnScreen(location);
        int saved=sampleCanvas.save();
        try {
            sampleCanvas.translate(location[0]-targetLocation[0],location[1]-targetLocation[1]);
            if(children) {
                sampleCanvas.clipRect(0,0,view.getWidth(),view.getHeight());
                sampleCanvas.translate(-view.getScrollX(),-view.getScrollY());
                view.draw(sampleCanvas);
            } else if(view.getBackground()!=null) {
                view.getBackground().draw(sampleCanvas);
            }
        } finally {
            sampleCanvas.restoreToCount(saved);
        }
    }

    private static void blur(int[] from,int[] to,int width,int height,int radius,boolean row) {
        for(int y=0;y<height;y++) {
            for(int x=0;x<width;x++) {
                int red=0,green=0,blue=0,count=0;
                for(int step=-radius;step<=radius;step++) {
                    int sx=row?x+step:x,sy=row?y:y+step;
                    if(sx<0||sx>=width||sy<0||sy>=height) continue;
                    int color=from[sy*width+sx];
                    red+=Color.red(color);green+=Color.green(color);blue+=Color.blue(color);
                    count++;
                }
                to[y*width+x]=Color.rgb(red/count,green/count,blue/count);
            }
        }
    }

    @Override public void getOutline(Outline outline) { outline.setRoundRect(getBounds(),radius); }
    @Override public void setAlpha(int value) {}
    @Override public void setColorFilter(ColorFilter value) {}
    @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
}
