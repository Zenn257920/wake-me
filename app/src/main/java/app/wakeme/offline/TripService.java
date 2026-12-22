package app.wakeme.offline;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.location.*;
import android.media.*;
import android.net.Uri;
import android.os.*;
import java.util.Locale;

public class TripService extends Service implements LocationListener {
    static final String STOP="stop", TEST="test", START="start", CHANNEL="trip", ALARM="alarm";
    static boolean active, ringing;
    static String status="Ready";
    static float meters=-1;
    private final Handler handler=new Handler(Looper.getMainLooper());
    private final Location target=new Location("stop");
    private LocationManager gps;
    private PowerManager.WakeLock wakeLock;
    private int radius;
    private long lastSeen;
    private float lastAccuracy=Float.MAX_VALUE;
    private MediaPlayer player;
    private Vibrator vibrator;
    private boolean test;

    static String format(float m) {
        return m<1000 ? Math.round(m)+" m" : String.format(Locale.US,"%.2f km",m/1000);
    }

    /** GPS alone often never fixes indoors or under a ferry roof; the fused
     *  and network providers fix fast and GPS refines them outdoors. */
    static String[] providers() {
        return Build.VERSION.SDK_INT>=31
            ? new String[]{LocationManager.FUSED_PROVIDER,LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER}
            : new String[]{LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER};
    }
    static boolean anyProviderEnabled(LocationManager lm) {
        for(String provider:providers()) {
            try { if(lm.isProviderEnabled(provider)) return true; }
            catch(IllegalArgumentException ignored) {}
        }
        return false;
    }
    static Location lastKnown(LocationManager lm) {
        Location best=null;
        for(String provider:providers()) {
            try {
                Location l=lm.getLastKnownLocation(provider);
                if(l!=null&&(best==null||l.getElapsedRealtimeNanos()>best.getElapsedRealtimeNanos())) best=l;
            } catch(IllegalArgumentException|SecurityException ignored) {}
        }
        return best;
    }
    static long ageMs(Location l) {
        return (SystemClock.elapsedRealtimeNanos()-l.getElapsedRealtimeNanos())/1000000;
    }

    static NotificationManager channels(Context c) {
        NotificationManager manager=c.getSystemService(NotificationManager.class);
        NotificationChannel trip=new NotificationChannel(CHANNEL,"Trip controls",NotificationManager.IMPORTANCE_LOW);
        manager.createNotificationChannel(trip);
        // Separate high-importance channel for ringing: the trip channel is
        // low (quiet while tracking) and existing installs keep that setting,
        // so the alarm needs its own channel to wake the screen.
        NotificationChannel alarm=new NotificationChannel(ALARM,"Wake-up alarm",NotificationManager.IMPORTANCE_HIGH);
        alarm.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        manager.createNotificationChannel(alarm);
        NotificationChannel warning=new NotificationChannel("warning","GPS warning",NotificationManager.IMPORTANCE_HIGH);
        manager.createNotificationChannel(warning);
        return manager;
    }

    private Notification notification() {
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),flags);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,TripService.class).setAction(STOP),flags);
        String title=ringing?(test?"Test alarm":"Wake up! Your stop is near"):meters<0?"WakeMe":format(meters)+" to your stop";
        Notification.Builder b=new Notification.Builder(this,ringing?ALARM:CHANNEL)
            .setSmallIcon(getApplicationInfo().icon)
            .setContentTitle(title).setContentText(status).setContentIntent(open)
            .setCategory(ringing?Notification.CATEGORY_ALARM:Notification.CATEGORY_SERVICE)
            .setOngoing(true).setOnlyAlertOnce(!ringing).setShowWhen(false)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .addAction(new Notification.Action.Builder((android.graphics.drawable.Icon)null,"Stop",stop).build());
        if(ringing&&(Build.VERSION.SDK_INT<34
                ||getSystemService(NotificationManager.class).canUseFullScreenIntent()))
            b.setFullScreenIntent(open,true);
        return b.build();
    }

    private void foreground() {
        if(Build.VERSION.SDK_INT>=29) {
            int type=ringing?ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK:ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION;
            startForeground(1,notification(),type);
        } else startForeground(1,notification());
    }

    @Override public int onStartCommand(Intent intent,int flags,int id) {
        if(intent==null||STOP.equals(intent.getAction())) {
            finishTrip("Stopped");
            return START_NOT_STICKY;
        }
        // Every startForegroundService call must reach startForeground, even
        // a double-tap while already active, or Android kills the app.
        if(active) { foreground(); return START_NOT_STICKY; }
        channels(this).cancel(2);
        active=true;
        ringing=false;
        meters=-1;
        lastSeen=0;
        lastAccuracy=Float.MAX_VALUE;
        test=TEST.equals(intent.getAction());
        try {
            foreground();
            PowerManager pm=getSystemService(PowerManager.class);
            wakeLock=pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"WakeMe:trip");
            wakeLock.setReferenceCounted(false);
            wakeLock.acquire(6*60*60*1000L);
            if(test) {
                ring();
                handler.postDelayed(()->finishTrip("Test complete"),5000);
            } else {
                SharedPreferences prefs=getSharedPreferences("home",MODE_PRIVATE);
                target.setLatitude(Double.parseDouble(prefs.getString("lat","")));
                target.setLongitude(Double.parseDouble(prefs.getString("lon","")));
                radius=prefs.getInt("radius",1000);
                status="Finding GPS · Alarm at "+format(radius);
                foreground();
                gps=getSystemService(LocationManager.class);
                if(!anyProviderEnabled(gps)) throw new IllegalStateException();
                for(String provider:providers()) {
                    try { gps.requestLocationUpdates(provider,3000L,0f,this); }
                    catch(IllegalArgumentException|SecurityException ignored) {}
                }
                watch();
                Location seed=lastKnown(gps);
                if(seed!=null&&ageMs(seed)<=120000) onLocationChanged(seed);
            }
        } catch(RuntimeException ex) {
            finishTrip("Could not start. Check GPS and permissions.");
        }
        return START_NOT_STICKY;
    }

    private void watch() {
        handler.removeCallbacks(lost);
        handler.postDelayed(lost,45000);
    }
    private final Runnable lost=()->{
        if(!active||ringing) return;
        meters=-1;
        status="GPS unavailable · Move near a window";
        NotificationManager nm=channels(this);
        nm.notify(1,notification());
        int flags=PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT;
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,MainActivity.class),flags);
        nm.notify(2,new Notification.Builder(this,"warning").setSmallIcon(getApplicationInfo().icon)
           .setContentTitle("WakeMe needs GPS").setContentText("Alarm waiting for a reliable signal.")
           .setOnlyAlertOnce(true).setContentIntent(open).build());
    };

    @Override public void onLocationChanged(Location fix) {
        if(!active||ringing) return;
        long elapsed=fix.getElapsedRealtimeNanos();
        if(elapsed<lastSeen||(elapsed==lastSeen&&fix.getAccuracy()>=lastAccuracy)) return;
        long age=ageMs(fix);
        if(age<0||age>60000||fix.getAccuracy()<=0||fix.getAccuracy()>1000) return;
        lastSeen=elapsed;
        lastAccuracy=fix.getAccuracy();
        meters=fix.distanceTo(target);
        watch();
        getSystemService(NotificationManager.class).cancel(2);
        if(Zone.inside(meters,radius,age,fix.getAccuracy())) {
            ring();
        } else {
            status="Tracking · GPS ±"+Math.round(fix.getAccuracy())+" m";
            getSystemService(NotificationManager.class).notify(1,notification());
        }
    }

    private void ring() {
        ringing=true;
        if(gps!=null) gps.removeUpdates(this);
        handler.removeCallbacks(lost);
        status=test?"Sound check · 5 seconds":"Inside "+format(radius)+" · Tap Stop";
        foreground();
        AudioAttributes audio=new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_ALARM)
            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build();
        vibrator=getSystemService(Vibrator.class);
        if(vibrator!=null&&vibrator.hasVibrator())
            vibrator.vibrate(VibrationEffect.createWaveform(new long[]{0,700,350,700,700},0),audio);
        for(int type:new int[]{RingtoneManager.TYPE_ALARM,RingtoneManager.TYPE_RINGTONE}) {
            try {
                Uri uri=RingtoneManager.getActualDefaultRingtoneUri(this,type);
                if(uri==null) continue;
                player=new MediaPlayer();
                player.setAudioAttributes(audio);
                player.setWakeMode(this,PowerManager.PARTIAL_WAKE_LOCK);
                player.setDataSource(this,uri);
                player.setLooping(true);
                player.prepare();
                player.start();
                return;
            } catch(Exception ex) {
                if(player!=null) player.release();
                player=null;
            }
        }
        status="No sound available · Check alarm ringtone";
        foreground();
    }
    private void finishTrip(String message) {
        status=message;
        stopSelf();
    }
    @Override public void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        if(gps!=null) gps.removeUpdates(this);
        if(player!=null) player.release();
        if(vibrator!=null) vibrator.cancel();
        if(wakeLock!=null&&wakeLock.isHeld()) wakeLock.release();
        getSystemService(NotificationManager.class).cancel(2);
        stopForeground(STOP_FOREGROUND_REMOVE);
        active=false;
        ringing=false;
        meters=-1;
        if(!status.startsWith("Could not")&&!status.equals("Test complete")) status="Stopped";
        super.onDestroy();
    }
    @Override public void onProviderDisabled(String provider) {
        if(active&&!ringing&&gps!=null&&!anyProviderEnabled(gps)) lost.run();
    }
    @Override public void onProviderEnabled(String provider) {}
    @Override public void onStatusChanged(String p,int s,Bundle b) {}
    @Override public IBinder onBind(Intent i) { return null; }
}
