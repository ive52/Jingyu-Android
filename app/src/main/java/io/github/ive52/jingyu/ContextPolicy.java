package io.github.ive52.jingyu;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;

/** Conservative local estimate, not a provider tokenizer. No account state is shared. */
final class ContextPolicy {
    static final int DEFAULT_CAPACITY = 16384;
    static int capacity(int value) { return Math.max(4096, Math.min(2000000, value)); }
    static int inputBudget(int capacity) { return capacity(capacity) * 3 / 4; }
    static int tokens(String text) {
        if (text == null) return 0;
        long units = 0;
        for (int i=0; i<text.length();) {
            int cp=text.codePointAt(i); i+=Character.charCount(cp);
            units += cp < 128 ? 1 : cp > 0xffff ? 12 : 6;
        }
        return (int)Math.min(Integer.MAX_VALUE, (units+2)/3);
    }
    static String fit(String text, int budget) {
        if (tokens(text)<=budget) return text;
        if (budget<32) return "";
        int left=0, right=text.length(), half=Math.max(0,(budget-tokens("\n[中段原文保存在聊天记录中]\n")-4)/2), used=0;
        while(left<right) { int cp=text.codePointAt(left), cost=tokens(new String(Character.toChars(cp)));
            if(used+cost>half)break; used+=cost;left+=Character.charCount(cp); }
        used=0;
        while(right>left) { int cp=text.codePointBefore(right), cost=tokens(new String(Character.toChars(cp)));
            if(used+cost>half)break;used+=cost;right-=Character.charCount(cp); }
        return text.substring(0,left)+"\n[中段原文保存在聊天记录中]\n"+text.substring(right);
    }
    static Set<String> terms(String text) {
        Set<String> terms=new HashSet<>();
        for(String word:text.toLowerCase(java.util.Locale.ROOT).split("[^a-z0-9]+")) if(word.length()>2)terms.add(word);
        int prev=-1;
        for(int i=0;i<text.length();) {int cp=text.codePointAt(i);i+=Character.charCount(cp);
            if(Character.UnicodeScript.of(cp)==Character.UnicodeScript.HAN) {
                if(prev!=-1)terms.add(new String(Character.toChars(prev))+new String(Character.toChars(cp))); prev=cp;
            } else prev=-1;
        }
        return terms;
    }
    static String memories(ArrayList<String> notes, String question, int budget) {
        Set<String> query=terms(question);
        ArrayList<Integer> order=new ArrayList<>();
        final int[] score=new int[notes.size()];
        for(int i=0;i<notes.size();i++) {
            for(String term:terms(notes.get(i)))if(query.contains(term))score[i]+=10;
            if(i>=notes.size()-4)score[i]+=5;
            if(score[i]>0)order.add(i);
        }
        order.sort((a,b)->score[a]==score[b]?Integer.compare(b,a):Integer.compare(score[b],score[a]));
        StringBuilder out=new StringBuilder();int remaining=budget;
        for(int id:order) {
            if(remaining<60)break;
            String note=fit(notes.get(id),Math.min(remaining-8,Math.max(100,budget/4)));
            out.append("• ").append(note).append('\n');remaining-=tokens(note)+8;
        }
        return out.toString();
    }
}
