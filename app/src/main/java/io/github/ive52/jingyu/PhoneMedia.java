package io.github.ive52.jingyu;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.util.Base64;
import android.widget.ImageView;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;

final class PhoneMedia {
    static final int PICK_IMAGE = 91;
    private static final int MAX_SOURCE = 24 * 1024 * 1024;
    private static final int MAX_JPEG = 384 * 1024;
    private static final int MAX_EDGE = 1200;
    private static final LinkedHashMap<String,String> STICKERS = new LinkedHashMap<>();

    static {
        STICKERS.put("greeting", "打招呼");
        STICKERS.put("expecting", "期待");
        STICKERS.put("nod", "点头");
        STICKERS.put("thumbs-up", "点赞");
        STICKERS.put("laugh", "笑");
        STICKERS.put("celebrate", "庆祝");
    }

    private PhoneMedia() {}

    static final class Item {
        final String label;
        final byte[] jpeg;

        Item(String label, byte[] jpeg) {
            if (jpeg.length == 0 || jpeg.length > MAX_JPEG) throw new IllegalArgumentException("图片大小超出限制。");
            this.label = label;
            this.jpeg = jpeg;
        }
    }

    static void pickImage(Activity activity) {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE);
        activity.startActivityForResult(intent, PICK_IMAGE);
    }

    static Item readImage(Context context, Uri uri) throws IOException {
        if (uri == null || !"content".equals(uri.getScheme())) throw new IOException("请选择设备上的图片。");
        File file = File.createTempFile("phone-image-", ".tmp", context.getCacheDir());
        try {
            try (InputStream input = context.getContentResolver().openInputStream(uri);
                 FileOutputStream output = new FileOutputStream(file)) {
                if (input == null) throw new IOException("无法读取所选图片。");
                byte[] buffer = new byte[8192];
                int total = 0;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    total += count;
                    if (total > MAX_SOURCE) throw new IOException("请选择小于 24 MB 的图片。");
                    output.write(buffer, 0, count);
                }
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getPath(), options);
            int edge = Math.max(options.outWidth, options.outHeight);
            if (options.outWidth <= 0 || options.outHeight <= 0 || edge > 32000)
                throw new IOException("无法打开这张图片，请选择常见格式的图片。");
            options.inJustDecodeBounds = false;
            options.inSampleSize = 1;
            while (edge / options.inSampleSize > MAX_EDGE * 2) options.inSampleSize *= 2;
            Bitmap decoded = BitmapFactory.decodeFile(file.getPath(), options);
            if (decoded == null) throw new IOException("无法打开这张图片。");
            Matrix transform = orientation(file);
            Bitmap upright = Bitmap.createBitmap(decoded, 0, 0, decoded.getWidth(), decoded.getHeight(), transform, true);
            try {
                return new Item("图片", encode(upright));
            } finally {
                if (upright != decoded) upright.recycle();
                decoded.recycle();
            }
        } finally {
            file.delete();
        }
    }

    private static Matrix orientation(File file) {
        Matrix transform = new Matrix();
        try {
            int value = new ExifInterface(file.getPath()).getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            switch (value) {
                case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: transform.setScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_180: transform.setRotate(180); break;
                case ExifInterface.ORIENTATION_FLIP_VERTICAL: transform.setScale(1, -1); break;
                case ExifInterface.ORIENTATION_TRANSPOSE: transform.setRotate(90); transform.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_90: transform.setRotate(90); break;
                case ExifInterface.ORIENTATION_TRANSVERSE: transform.setRotate(-90); transform.postScale(-1, 1); break;
                case ExifInterface.ORIENTATION_ROTATE_270: transform.setRotate(-90); break;
                default: break;
            }
        } catch (IOException ignored) {}
        return transform;
    }

    private static byte[] encode(Bitmap source) throws IOException {
        int edge = Math.max(source.getWidth(), source.getHeight());
        float scale = Math.min(1f, (float) MAX_EDGE / edge);
        Bitmap flattened = Bitmap.createBitmap(Math.max(1, Math.round(source.getWidth() * scale)),
                Math.max(1, Math.round(source.getHeight() * scale)), Bitmap.Config.ARGB_8888);
        try {
            Canvas canvas = new Canvas(flattened);
            canvas.drawColor(Color.WHITE);
            canvas.scale(scale, scale);
            android.graphics.Paint paint = new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG);
            canvas.drawBitmap(source, 0, 0, paint);
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            for (int quality : new int[]{86, 72, 55, 40}) {
                output.reset();
                if (flattened.compress(Bitmap.CompressFormat.JPEG, quality, output) && output.size() <= MAX_JPEG)
                    return output.toByteArray();
            }
            throw new IOException("图片过大，请裁剪后再发送。");
        } finally {
            flattened.recycle();
        }
    }

    static ImageView preview(Context context, Item item) {
        return preview(context, item, false);
    }

    static ImageView preview(Context context, Item item, boolean thumbnail) {
        ImageView view = new ImageView(context);
        view.setAdjustViewBounds(true);
        view.setScaleType(ImageView.ScaleType.FIT_CENTER);
        view.setContentDescription(item.label);
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = thumbnail ? 8 : 2;
        view.setImageBitmap(BitmapFactory.decodeByteArray(item.jpeg, 0, item.jpeg.length, options));
        return view;
    }

    private static Bitmap sticker(String id) {
        Bitmap image=Bitmap.createBitmap(256,256,Bitmap.Config.ARGB_8888);
        Canvas canvas=new Canvas(image);
        canvas.drawColor(0xffecf9fd);
        android.graphics.Paint pen=new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pen.setColor(0xff8bd5e6);
        canvas.drawOval(28,36,220,197,pen);
        pen.setColor(0xff14415b);
        pen.setStrokeWidth(7);
        pen.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        boolean happy="laugh".equals(id)||"celebrate".equals(id);
        for(int x:new int[]{87,160}) {
            if(happy){
                pen.setStyle(android.graphics.Paint.Style.STROKE);
                canvas.drawArc(x-14,90,x+14,116,200,140,false,pen);
                pen.setStyle(android.graphics.Paint.Style.FILL);
            } else canvas.drawCircle(x,"nod".equals(id)?122:100,"expecting".equals(id)?13:9,pen);
        }
        pen.setStyle(android.graphics.Paint.Style.STROKE);
        canvas.drawArc(101,115,146,153,15,150,false,pen);
        pen.setStyle(android.graphics.Paint.Style.FILL);
        pen.setColor(0xffffae91);
        canvas.drawOval(53,124,83,139,pen);canvas.drawOval(164,124,194,139,pen);
        pen.setTextAlign(android.graphics.Paint.Align.CENTER);
        pen.setColor(0xff14415b); pen.setTextSize(30);
        canvas.drawText(STICKERS.get(id),128,235,pen);
        return image;
    }

    static ImageView stickerView(Context context,String id,boolean animate) {
        ImageView view=new ImageView(context);
        if(!STICKERS.containsKey(id))return view;
        view.setContentDescription("表情 · "+STICKERS.get(id));
        view.setImageBitmap(sticker(id));
        if(animate)android.animation.ObjectAnimator.ofFloat(view,"rotation",0,-8,8,-5,0).setDuration(740).start();
        return view;
    }

    static String stickerId(Item item) {
        for(String id:STICKERS.keySet()) if(("表情 · "+STICKERS.get(id)).equals(item.label))return id;
        return "";
    }
    static void chooseSticker(PhoneChatActivity activity,long profileId,Consumer<Item> selected){
        SharedPreferences prefs=activity.getSharedPreferences("phone-stickers",Context.MODE_PRIVATE);
        String key=Long.toString(profileId);
        List<String> usual=new ArrayList<>();
        for(String id:prefs.getString(key,"").split(","))if(STICKERS.containsKey(id)&&!usual.contains(id))usual.add(id);
        android.widget.LinearLayout content=activity.dialogContent("表情包");
        android.app.Dialog dialog=activity.dialog(content);
        for(boolean frequent:new boolean[]{true,false}){
            if(frequent&&usual.isEmpty())continue;
            activity.addSection(content,frequent?"常用":"全部");
            List<String> ids=frequent?usual:new ArrayList<>(STICKERS.keySet());
            android.widget.LinearLayout row=null;
            for(int n=0;n<ids.size();n++){
                String id=ids.get(n);
                if(n%4==0){row=new android.widget.LinearLayout(activity);content.addView(row);}
                ImageView image=stickerView(activity,id,false);
                row.addView(image,new android.widget.LinearLayout.LayoutParams(activity.dp(64),activity.dp(62)));
                image.setOnClickListener(v->{
                    try{selected.accept(loadSticker(activity,id));usual.remove(id);usual.add(0,id);
                        prefs.edit().putString(key,String.join(",",usual)).apply();dialog.dismiss();}
                    catch(IOException e){WhaleDialog.notice(activity, "无法打开表情。");}
                });
                image.setOnLongClickListener(v->{activity.previewImage("表情 · "+STICKERS.get(id),stickerView(activity,id,true));return true;});
            }
        }
        content.addView(activity.button("关闭",false,dialog::dismiss));dialog.show();activity.sizeDialog(dialog);
    }
    private static Item loadSticker(Context context, String id) throws IOException {
        Bitmap image=sticker(id);
        try { return new Item("表情 · " + STICKERS.get(id), encode(image)); }
        finally { image.recycle(); }
    }

    static JSONObject visionMessage(String text, byte[] quotedJpeg, byte[] attachedJpeg) throws Exception {
        if (quotedJpeg == null && attachedJpeg == null) return PhoneBrain.message("user", text);
        JSONArray parts = new JSONArray();
        if (!text.isEmpty()) parts.put(textPart(text));
        if (quotedJpeg != null) {
            parts.put(textPart("上文明确引用的历史图片："));
            parts.put(imagePart(quotedJpeg));
        }
        if (attachedJpeg != null) {
            parts.put(textPart("当前消息所附的图片："));
            if (quotedJpeg == null || !Arrays.equals(quotedJpeg, attachedJpeg)) parts.put(imagePart(attachedJpeg));
            else parts.put(textPart("与引用图片相同。"));
        }
        return new JSONObject().put("role", "user").put("content", parts);
    }

    private static JSONObject textPart(String text) throws Exception {
        return new JSONObject().put("type", "text").put("text", text);
    }

    private static JSONObject imagePart(byte[] jpeg) throws Exception {
        String url = "data:image/jpeg;base64," + Base64.encodeToString(jpeg, Base64.NO_WRAP);
        return new JSONObject().put("type", "image_url").put("image_url", new JSONObject().put("url", url));
    }
}
