package io.github.ive52.jingyu;
import java.util.ArrayList;
public final class ContextPolicyTest {
    static void check(boolean value,String name){if(!value)throw new AssertionError(name);}
    public static void main(String[] args){
        check(ContextPolicy.tokens("你好")>ContextPolicy.tokens("hi"),"Chinese estimate");
        String text="早期约定"+new String(new char[1000]).replace('\0','鱼')+"最后的问题";
        check(ContextPolicy.tokens(ContextPolicy.fit(text,100))<=100,"bounded memory");
        ArrayList<String> facts=new ArrayList<>();facts.add("我不能吃花生，花生过敏。");
        for(int i=0;i<40;i++)facts.add("第"+i+"天想听歌曲");
        check(ContextPolicy.memories(facts,"花生能吃吗",500).contains("过敏"),"retrieve older relevant memory");
        check(ContextPolicy.memories(new ArrayList<>(),"花生",500).isEmpty(),"no other profile state");
        check(ContextPolicy.inputBudget(4096)==3072,"reserve reply space");
        System.out.println("ContextPolicyTest passed");
    }
}
