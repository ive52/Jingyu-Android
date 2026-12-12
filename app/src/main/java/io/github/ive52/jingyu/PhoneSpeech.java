package io.github.ive52.jingyu;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.speech.RecognizerIntent;
import java.util.ArrayList;

final class PhoneSpeech {
    static final int REQUEST = 6018;

    private PhoneSpeech() {}

    static boolean start(Activity activity) {
        Intent prompt = new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                .putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                .putExtra(RecognizerIntent.EXTRA_PROMPT, "说一条要发给小鲸鱼的消息");
        try {
            activity.startActivityForResult(prompt, REQUEST);
            return true;
        } catch (ActivityNotFoundException | SecurityException error) {
            WhaleDialog.notice(activity, "手机暂时没有可用的系统语音输入。");
            return false;
        }
    }

    static String result(int resultCode, Intent data) {
        if (resultCode != Activity.RESULT_OK || data == null) return "";
        ArrayList<String> results = data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        if (results == null || results.isEmpty() || results.get(0) == null) return "";
        return results.get(0).trim();
    }
}
