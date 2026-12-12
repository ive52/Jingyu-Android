package io.github.ive52.jingyu;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class MessagePresentation {
    private static final Pattern FACE = Pattern.compile(
            "[（(](?=[^()（）\\n]{1,24}[）)])[^()（）\\n]*[ω▽∀益Д˘・•^][^()（）\\n]*[）)]");

    private static final Pattern SERIOUS = Pattern.compile(
            "不要.{0,8}动作|不用.{0,8}动作|别.{0,8}动作|不加.{0,4}动作|直接回答|只输出|严肃|翻译|代码|报错|故障|诊断|医院|医生|急诊|急救|生病|疼痛|自杀|自残|不想活|去世|过世|葬礼|暴力|伤害|报警|危险|失业|分手|住院");
    private static final Pattern ASIDE = Pattern.compile("[（(][^()（）\\n]+[）)]|\\*[^*\\n]+\\*|【[^】\\n]+】");
    private static final Pattern GREETING = Pattern.compile("(?:小鲸鱼[，,！! ]*)?(?:你好(?:呀|啊|哇)?|嗨+|哈[啰喽]|早(?:上好|安|呀)?|晚上好|下午好|在吗|在不在)[呀啊嘛～~!！?？。. ]*");
    private static final Pattern REST = Pattern.compile("晚安|先睡啦|要睡了");
    private static final Pattern COMPANY = Pattern.compile("抱抱|陪陪我|陪我聊|有点累|好累|不开心|心情不好");
    private static final Pattern PLAY = Pattern.compile("猜猜|猜谜|玩个游戏|玩游戏");
    private static final Pattern HAPPY = Pattern.compile("哈哈|太开心|好开心|真开心|好耶");

    static String chatReply(String question, String answer, String previous) {
        if (ASIDE.matcher(FACE.matcher(answer).replaceAll("")).find() || answer.contains("```") || answer.length() > 400 ||
                SERIOUS.matcher(question).find() || SERIOUS.matcher(answer).find() || SERIOUS.matcher(previous).find()) return answer;
        String action;
        if (GREETING.matcher(question.trim()).matches()) action = "挥了挥小鳍";
        else if (REST.matcher(question).find()) action = "轻轻摆了摆尾巴";
        else if (COMPANY.matcher(question).find()) action = "安静地游近了些";
        else if (PLAY.matcher(question).find()) action = "好奇地探出脑袋";
        else if (HAPPY.matcher(question).find() && HAPPY.matcher(answer).find()) action = "高兴地晃了晃尾巴";
        else return answer;
        return "（" + action + "）" + answer;
    }

    static String sticker(String question,String answer) {
        if(SERIOUS.matcher(question).find()||SERIOUS.matcher(answer).find())return null;
        if(GREETING.matcher(question.trim()).matches())return "greeting";
        if(PLAY.matcher(question).find())return "expecting";
        if(answer.matches("(?s).*(恭喜|太棒了|好耶|庆祝).*"))return "celebrate";
        if(answer.matches("(?s).*(厉害|点赞|真棒).*"))return "thumbs-up";
        if(answer.matches("(?s).*(哈哈|笑死|好好笑).*"))return "laugh";
        if(answer.matches("(?s)^(好呀|好啊|好哇|对呀|没错|嗯嗯).*"))return "nod";
        return null;
    }
    static String spoken(String value) {
        return FACE.matcher(value).replaceAll("").replaceAll("（(?:挥了挥小鳍|轻轻摆了摆尾巴|安静地游近了些|好奇地探出脑袋|高兴地晃了晃尾巴|捂脸|眨眼|点头)）","").trim();
    }


    static String foldedFace(String body) {
        if (body == null || body.isEmpty()) return "";
        Matcher match = FACE.matcher(body);
        return match.find() ? match.group() : "";
    }
}
