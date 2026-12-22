package app.wakeme.offline;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.location.*;
import android.media.AudioManager;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.view.*;
import android.widget.*;
import java.util.Locale;

public class MainActivity extends Activity implements LocationListener {
    private static final int INK=0xff112c30, GREEN=0xff076954, SOFT=0xffe6efe9,
        MUTED=0xff516863, MINT=0xffa3f1c3, WHITE=Color.WHITE;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final int[] ranges={300,500,1000,2000};
    private final Button[] choices=new Button[4];
    private SharedPreferences prefs;
    private LocationManager gps;
    private TextView distance,state,home,volume;
    private Button start,test,here,edit,mapBtn,battery;
    private float bestAccuracy=-1;
    private String pending;
    private boolean locating;
    private ZoneDial dial;
    private final Runnable refresh=new Runnable(){
        public void run(){update();ui.postDelayed(this,1000);}
    };
    private final Runnable timeout=()->{
        cancelFix();
        toast("No reliable GPS. Try outdoors, or choose home on the map.");
    };
    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private GradientDrawable bg(int c,int r){
        GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(r));return d;
    }
    private LinearLayout box(boolean row){
        LinearLayout v=new LinearLayout(this);
        v.setOrientation(row?LinearLayout.HORIZONTAL:LinearLayout.VERTICAL);
        v.setGravity(Gravity.CENTER_VERTICAL);
        return v;
    }
    private void put(LinearLayout parent,View v,int top){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,-2);
        lp.topMargin=dp(top);parent.addView(v,lp);
    }
    private void across(LinearLayout parent,View v){
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,-2,1f);
        if(parent.getChildCount()>0)lp.leftMargin=dp(6);
        parent.addView(v,lp);
    }
    private TextView label(String t,int size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(t);v.setTextSize(size);v.setTextColor(color);
        if(bold)v.setTypeface(Typeface.DEFAULT_BOLD);return v;
    }
    private Button action(String text,Runnable f){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextSize(14);
        b.setTextColor(GREEN);b.setBackground(bg(SOFT,14));b.setMinHeight(dp(50));
        b.setTypeface(Typeface.DEFAULT_BOLD);b.setPadding(dp(4),dp(6),dp(4),dp(6));
        b.setOnClickListener(v->f.run());return b;
    }

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        setVolumeControlStream(AudioManager.STREAM_ALARM);
        prefs=getSharedPreferences("home",MODE_PRIVATE);
        gps=getSystemService(LocationManager.class);
        ScrollView scroll=new ScrollView(this);
        scroll.setOnApplyWindowInsetsListener((v,insets)->{
            v.setPadding(insets.getSystemWindowInsetLeft(),insets.getSystemWindowInsetTop(),
                insets.getSystemWindowInsetRight(),insets.getSystemWindowInsetBottom());
            return insets;
        });
        if(Build.VERSION.SDK_INT>=30)getWindow().setDecorFitsSystemWindows(false);
        LinearLayout page=box(false);
        page.setPadding(dp(18),dp(12),dp(18),dp(26));
        scroll.addView(page);
        LinearLayout top=box(true);
        across(top,label("WakeMe",27,INK,true));
        TextView offline=label("●  OFFLINE GPS",11,GREEN,true);
        offline.setGravity(Gravity.END);across(top,offline);
        put(page,top,0);
        FrameLayout panel=new FrameLayout(this);
        panel.setBackground(bg(INK,26));
        dial=new ZoneDial();panel.addView(dial,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout stats=box(false);stats.setPadding(dp(8),dp(32),dp(8),dp(32));
        TextView head=label("DISTANCE TO HOME",11,MINT,true);head.setLetterSpacing(.14f);
        distance=label("—",38,WHITE,true);state=label("",14,MINT,false);
        for(TextView l:new TextView[]{head,distance,state}){l.setGravity(Gravity.CENTER);put(stats,l,6);}
        panel.addView(stats);put(page,panel,16);
        LinearLayout stop=box(false);stop.setBackground(bg(WHITE,20));
        stop.setPadding(dp(14),dp(14),dp(14),dp(14));
        put(stop,label("Home  ·  အိမ်ဆင်းမယ့်နေရာ",16,INK,true),0);
        home=label("",14,MUTED,false);put(stop,home,6);
        LinearLayout buttons=box(true);
        here=action("Save current GPS",()->{if(locating) cancelFix();else request("capture");});
        edit=action("Coordinates",()->coordinates(null,null));
        across(buttons,here);across(buttons,edit);put(stop,buttons,12);
        mapBtn=action("Choose on map · မြေပုံပေါ် ရွေးပါ",
            ()->startActivity(new Intent(this,MapActivity.class)));
        put(stop,mapBtn,8);put(page,stop,14);
        put(page,label("Wake me within",16,INK,true),20);
        LinearLayout row=box(true);
        for(int i=0;i<ranges.length;i++){
            int r=ranges[i];
            choices[i]=action(r>=1000?r/1000+" km":r+" m",()->{
                prefs.edit().putInt("radius",r).apply();update();
            });
            across(row,choices[i]);
        }
        put(page,row,10);
        start=action("Start alarm",()->{
            if(TripService.active) stopService(new Intent(this,TripService.class));
            else if(!prefs.contains("lat")) toast("Save your stop first.");
            else request(TripService.START);
        });
        start.setMinHeight(dp(60));start.setTextSize(18);put(page,start,18);
        test=action("Test sound & vibration · 5s",()->request(TripService.TEST));
        put(page,test,10);
        volume=label("",13,GREEN,true);put(page,volume,12);
        battery=action("Allow unrestricted battery · GPS မရပ်အောင်",()->{
            try{startActivity(new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                Uri.parse("package:"+getPackageName())));}
            catch(RuntimeException e){toast("Open Settings → Apps → WakeMe → Battery → Unrestricted.");}
        });
        put(page,battery,10);
        put(page,label("ဆင်းမယ့်နေရာမှာ GPS ကို တစ်ခါသိမ်းပါ။ ဖယ်ရီပေါ်တက်ရင် Start alarm နှိပ်ပါ။",14,INK,false),10);
        put(page,label("Straight-line distance. Starts ringing immediately if already inside the zone. Check alarm volume and Do Not Disturb before you sleep.",13,MUTED,false),8);
        setContentView(scroll);
    }
    private void update(){
        boolean active=TripService.active;
        float m=TripService.meters;
        distance.setText(TripService.ringing?"Wake up!":m<0?"—":TripService.format(m));
        state.setText(locating?"Finding GPS…"+(bestAccuracy>0?" ±"+Math.round(bestAccuracy)+" m":"")
            :TripService.status);
        dial.invalidate();
        home.setText(prefs.contains("lat")?prefs.getString("lat","")+", "+prefs.getString("lon",""):"Save your stop here, pick it on the map, or enter its coordinates.");
        here.setText(locating?"Cancel GPS":"Save current GPS");
        int radius=prefs.getInt("radius",1000);
        for(int i=0;i<choices.length;i++){
            boolean on=radius==ranges[i];
            Button b=choices[i];b.setSelected(on);
            b.setBackground(bg(on?INK:WHITE,14));b.setTextColor(on?WHITE:INK);
            b.setEnabled(!active);b.setAlpha(active&&!on?.5f:1);
        }
        start.setText(active?"Stop alarm":"Start alarm");
        start.setBackground(bg(active?0xffac3727:GREEN,18));start.setTextColor(WHITE);
        start.setEnabled(!locating);start.setAlpha(locating?.5f:1);
        test.setVisibility(active||locating?View.GONE:View.VISIBLE);
        here.setEnabled(!active);edit.setEnabled(!active&&!locating);
        mapBtn.setEnabled(!active&&!locating);
        here.setAlpha(active?.45f:1);edit.setAlpha(edit.isEnabled()?1:.45f);
        mapBtn.setAlpha(mapBtn.isEnabled()?1:.45f);
        boolean exempt=getSystemService(PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
        battery.setVisibility(exempt?View.GONE:View.VISIBLE);
        AudioManager audio=getSystemService(AudioManager.class);
        int current=audio.getStreamVolume(AudioManager.STREAM_ALARM);
        volume.setText(current==0?"Alarm volume is muted!":"Alarm volume  "+current+" / "+audio.getStreamMaxVolume(AudioManager.STREAM_ALARM));
    }

    private boolean granted(String p){return checkSelfPermission(p)==PackageManager.PERMISSION_GRANTED;}
    private void request(String action){
        pending=action;
        if(!TripService.TEST.equals(action)&&!granted(Manifest.permission.ACCESS_FINE_LOCATION)){
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},1);return;
        }
        if("capture".equals(action)){
            if(!gpsReady())return;
            Location seed=TripService.lastKnown(gps);
            if(seed!=null&&TripService.ageMs(seed)<=30000&&seed.getAccuracy()>0&&seed.getAccuracy()<=50){
                coordinates(Double.toString(seed.getLatitude()),Double.toString(seed.getLongitude()));
                return;
            }
            locating=true;bestAccuracy=-1;update();
            for(String provider:TripService.providers()){
                try{gps.requestLocationUpdates(provider,1000L,0f,this);}
                catch(IllegalArgumentException|SecurityException ignored){}
            }
            ui.postDelayed(timeout,60000);return;
        }
        if(Build.VERSION.SDK_INT>=33&&!granted(Manifest.permission.POST_NOTIFICATIONS)){
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},2);return;
        }
        NotificationManager nm=TripService.channels(this);
        if(!nm.areNotificationsEnabled()||nm.getNotificationChannel(TripService.CHANNEL).getImportance()==0){
            toast("Enable notifications for the Stop button.");
            startActivity(new Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE,getPackageName()));return;
        }
        if(TripService.START.equals(action)&&!gpsReady())return;
        if(getSystemService(AudioManager.class).getStreamVolume(AudioManager.STREAM_ALARM)==0){
            toast("Turn up alarm volume with the volume keys.");return;
        }
        try {
            startForegroundService(new Intent(this,TripService.class).setAction(action));
            ui.postDelayed(this::update,250);
        } catch(RuntimeException e){toast("Unable to start. Check permissions.");}
    }
    private boolean gpsReady(){
        if(TripService.anyProviderEnabled(gps))return true;
        toast("Enable Location, then try again.");
        startActivity(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS));return false;
    }
    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(pending==null)return;
        if(code==1&&!granted(Manifest.permission.ACCESS_FINE_LOCATION)||
           code==2&&!granted(Manifest.permission.POST_NOTIFICATIONS)){
            toast("Allow precise location and notifications in app settings.");return;
        }
        request(pending);
    }
    private void toast(String s){Toast.makeText(this,s,Toast.LENGTH_LONG).show();}
    private void cancelFix(){
        if(locating)gps.removeUpdates(this);
        locating=false;bestAccuracy=-1;ui.removeCallbacks(timeout);update();
    }
    private void coordinates(String lat,String lon){
        LinearLayout form=box(false);form.setPadding(dp(22),dp(10),dp(22),0);
        EditText a=new EditText(this),b=new EditText(this);
        a.setHint("Latitude (−90 to 90)");b.setHint("Longitude (−180 to 180)");
        a.setText(lat==null?prefs.getString("lat",""):lat);
        b.setText(lon==null?prefs.getString("lon",""):lon);
        for(EditText field:new EditText[]{a,b}) {
            field.setSingleLine();field.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|
                android.text.InputType.TYPE_NUMBER_FLAG_SIGNED|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            put(form,field,6);
        }
        AlertDialog dialog=new AlertDialog.Builder(this).setTitle("Save your stop").setView(form)
            .setNegativeButton("Cancel",null).setPositiveButton("Save",null).show();
        dialog.getButton(-1).setOnClickListener(v->{
            try {
                double x=Double.parseDouble(a.getText().toString().trim());
                double y=Double.parseDouble(b.getText().toString().trim());
                if(!Zone.valid(x,y)) throw new NumberFormatException();
                prefs.edit().putString("lat",String.format(Locale.US,"%.6f",x))
                    .putString("lon",String.format(Locale.US,"%.6f",y)).apply();
                dialog.dismiss();update();
            } catch(NumberFormatException error){toast("Enter valid latitude and longitude in decimal degrees.");}
        });
    }
    @Override public void onLocationChanged(Location l){
        if(!locating)return;
        long age=TripService.ageMs(l);
        if(age<0||age>15000||l.getAccuracy()<=0)return;
        if(bestAccuracy<0||l.getAccuracy()<bestAccuracy){bestAccuracy=l.getAccuracy();update();}
        if(l.getAccuracy()>100)return;
        cancelFix();coordinates(Double.toString(l.getLatitude()),Double.toString(l.getLongitude()));
    }
    @Override public void onProviderDisabled(String p){
        if(!TripService.anyProviderEnabled(gps))cancelFix();
    }
    @Override public void onProviderEnabled(String p){}
    @Override public void onStatusChanged(String p,int s,Bundle b){}
    @Override protected void onResume(){super.onResume();ui.post(refresh);}
    @Override protected void onPause(){super.onPause();ui.removeCallbacksAndMessages(null);cancelFix();}

    private class ZoneDial extends View {
        private final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
        ZoneDial(){super(MainActivity.this);}
        @Override protected void onDraw(Canvas c){
            float x=getWidth()*.5f,y=getHeight()*.5f;
            paint.setStyle(Paint.Style.STROKE);paint.setStrokeWidth(dp(1));
            paint.setColor(0x215be7bc);
            for(int i=0;i<5;i++)c.drawCircle(x,y,dp(63+i*26),paint);
            paint.setStyle(Paint.Style.FILL);paint.setColor(TripService.ringing?0xffff8760:MINT);
            c.drawCircle(x+dp(76),y-dp(46),dp(4),paint);
        }
    }
}
