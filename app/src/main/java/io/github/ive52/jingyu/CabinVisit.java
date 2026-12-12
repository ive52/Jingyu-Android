package io.github.ive52.jingyu;

import android.app.*;
import android.app.job.*;
import android.content.*;
import android.os.PersistableBundle;
import org.json.*;
import java.time.LocalDate;
import java.time.LocalTime;

public final class CabinVisit extends JobService {
    static void schedule(Context context,String scope) {
        if(!scope.startsWith("phone:"))return;
        long person=Long.parseLong(scope.substring(6));
        int id=Math.toIntExact(person)+53000;
        JobScheduler scheduler=context.getSystemService(JobScheduler.class);
        SharedPreferences prefs=WhaleCompanion.data(context,scope);
        if(!prefs.getBoolean("initiative",false)&&!prefs.getBoolean("post",false)){scheduler.cancel(id);return;}
        PersistableBundle extras=new PersistableBundle();extras.putLong("person",person);
        scheduler.schedule(new JobInfo.Builder(id,new ComponentName(context,CabinVisit.class))
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPeriodic(3*60*60*1000L)
            .setExtras(extras).setPersisted(true).build());
    }

    @Override public boolean onStartJob(JobParameters params) {
        long id=params.getExtras().getLong("person");String scope="phone:"+id;
        SharedPreferences prefs=WhaleCompanion.data(this,scope);
        int hour=LocalTime.now().getHour(),start=prefs.getInt("quietStart",22),end=prefs.getInt("quietEnd",8);
        boolean quiet=start>end?(hour>=start||hour<end):(hour>=start&&hour<end);
        String day=LocalDate.now().toString();
        boolean letters=prefs.getBoolean("initiative",false),posts=prefs.getBoolean("post",false);
        long source=prefs.getLong("lastTurnAt",0);
        if(quiet||(!letters&&!posts)||day.equals(prefs.getString("visited",""))||source<=prefs.getLong("visitSourceAt",0))return false;
        new Thread(()->{
            try(PhoneHistory history=new PhoneHistory(this)){
                PhoneHistory.Profile p=history.profile(id);
                if(p.sealed.isEmpty())return;
                JSONArray messages=new JSONArray().put(PhoneBrain.message("system","你是小鲸鱼。根据下面最近的真实私聊写一句自然的简短跟进，避免编造已经做过的事情。"));
                try(android.database.Cursor rows=history.turns(id,p.window)){
                    if(!rows.moveToLast()||rows.isNull(1))return;
                    messages.put(PhoneBrain.message("user",rows.getString(0))).put(PhoneBrain.message("assistant",rows.getString(1)));
                }
                boolean letter=letters&&(!posts||!prefs.getBoolean("previousLetter",false));
                String enabled=letter?"initiative":"post";
                if(!prefs.getBoolean(enabled,false))return;
                String key=PhoneBrain.unseal(p.sealed);
                messages.put(PhoneBrain.message("user",letter?"就上次聊到的具体事情给我留一封简短私信。":"根据这次聊天写一条简短私人动态，略去隐私细节。"));
                String reply=PhoneBrain.complete(this,id,p.base,key,p.model,messages);
                synchronized(prefs){
                    if(!prefs.getBoolean(enabled,false)||day.equals(prefs.getString("visited",""))||
                        source<=prefs.getLong("visitSourceAt",0))return;
                    SharedPreferences.Editor save=prefs.edit().putString("visited",day)
                        .putLong("visitSourceAt",source).putBoolean("previousLetter",letter);
                    if(letter)save.putBoolean("unread",true);
                    WhaleCompanion.append(prefs,save,letter?"letters":"posts",reply);
                    save.apply();
                }
                if(letter) {
                    NotificationManager n=getSystemService(NotificationManager.class);
                    n.createNotificationChannel(new NotificationChannel("cabin_letters","小鲸鱼来信",NotificationManager.IMPORTANCE_DEFAULT));
                    if(n.areNotificationsEnabled()){
                        Intent show=new Intent(this,WhaleCompanion.class).putExtra("scope",scope).putExtra("tab","letters");
                        PendingIntent action=PendingIntent.getActivity(this,params.getJobId(),show,PendingIntent.FLAG_UPDATE_CURRENT|PendingIntent.FLAG_IMMUTABLE);
                        n.notify(params.getJobId(),new Notification.Builder(this,"cabin_letters").setSmallIcon(R.drawable.app_icon)
                            .setContentTitle("小鲸鱼来信").setContentText("打开查看本次跟进。").setAutoCancel(true).setContentIntent(action).build());
                    }
                }
            }catch(Exception e){android.util.Log.w("Jingyu","Scheduled cabin visit unavailable");}
            finally{jobFinished(params,false);}
        },"jingyu-cabin-visit").start();
        return true;
    }
    @Override public boolean onStopJob(JobParameters params){return false;}
}
