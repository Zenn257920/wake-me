package app.wakeme.offline;

import android.Manifest;
import android.app.Activity;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;
import java.io.File;
import java.util.Locale;
import org.osmdroid.config.Configuration;
import org.osmdroid.config.IConfigurationProvider;
import org.osmdroid.events.MapEventsReceiver;
import org.osmdroid.tileprovider.tilesource.TileSourceFactory;
import org.osmdroid.util.GeoPoint;
import org.osmdroid.views.MapView;
import org.osmdroid.views.overlay.MapEventsOverlay;
import org.osmdroid.views.overlay.Marker;
import org.osmdroid.views.overlay.Polygon;

/** Pick the home stop on an OpenStreetMap map. Tiles need internet once;
 *  the saved coordinates and the alarm itself stay fully offline. */
public class MapActivity extends Activity implements MapEventsReceiver {
    private static final int INK=0xff112c30, GREEN=0xff076954, SOFT=0xffe6efe9, MUTED=0xff516863;
    private static final GeoPoint YANGON=new GeoPoint(16.8409,96.1735);
    private MapView map;
    private Marker pin;
    private Polygon zone;
    private GeoPoint picked;
    private TextView coords;
    private Button save;
    private SharedPreferences prefs;

    private int dp(int n){return Math.round(getResources().getDisplayMetrics().density*n);}
    private GradientDrawable bg(int c,int r){
        GradientDrawable d=new GradientDrawable();d.setColor(c);d.setCornerRadius(dp(r));return d;
    }
    private Button action(String text,Runnable f){
        Button b=new Button(this);b.setText(text);b.setAllCaps(false);b.setTextSize(14);
        b.setTextColor(GREEN);b.setBackground(bg(SOFT,14));b.setMinHeight(dp(50));
        b.setTypeface(Typeface.DEFAULT_BOLD);b.setPadding(dp(4),dp(6),dp(4),dp(6));
        b.setOnClickListener(v->f.run());return b;
    }

    @Override protected void onCreate(Bundle saved){
        super.onCreate(saved);
        prefs=getSharedPreferences("home",MODE_PRIVATE);
        IConfigurationProvider cfg=Configuration.getInstance();
        // OSM tile servers 403 generic/package-only user agents; identify the app + contact.
        cfg.setUserAgentValue("WakeMe/1.0 (Android; +https://github.com/Zenn257920/wake-me)");
        cfg.setOsmdroidBasePath(new File(getCacheDir(),"osmdroid2"));
        cfg.setOsmdroidTileCache(new File(getCacheDir(),"osmdroid2/tiles"));

        LinearLayout page=new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        TextView title=new TextView(this);
        title.setText("Choose home on map · အိမ်နေရာ ရွေးပါ");
        title.setTextSize(17);title.setTextColor(INK);title.setTypeface(Typeface.DEFAULT_BOLD);
        title.setPadding(dp(16),dp(14),dp(16),dp(4));
        page.addView(title);
        TextView hint=new TextView(this);
        hint.setText("Tap the map to drop the pin. Drag the pin to adjust.");
        hint.setTextSize(13);hint.setTextColor(MUTED);
        hint.setPadding(dp(16),0,dp(16),dp(10));
        page.addView(hint);

        FrameLayout frame=new FrameLayout(this);
        map=new MapView(this);
        map.setTileSource(TileSourceFactory.MAPNIK);
        map.setMultiTouchControls(true);
        map.setBuiltInZoomControls(false);
        frame.addView(map,new FrameLayout.LayoutParams(-1,-1));
        TextView credit=new TextView(this);
        credit.setText("© OpenStreetMap contributors");
        credit.setTextSize(11);credit.setTextColor(INK);
        credit.setBackgroundColor(0xb3ffffff);
        credit.setPadding(dp(6),dp(2),dp(6),dp(2));
        FrameLayout.LayoutParams creditLp=new FrameLayout.LayoutParams(-2,-2,Gravity.BOTTOM|Gravity.START);
        frame.addView(credit,creditLp);
        Button mine=action("◎ My location",this::centerOnMe);
        FrameLayout.LayoutParams mineLp=new FrameLayout.LayoutParams(-2,-2,Gravity.TOP|Gravity.END);
        mineLp.setMargins(dp(10),dp(10),dp(10),dp(10));
        frame.addView(mine,mineLp);
        page.addView(frame,new LinearLayout.LayoutParams(-1,0,1f));

        LinearLayout bar=new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setPadding(dp(16),dp(10),dp(16),dp(16));
        coords=new TextView(this);
        coords.setTextSize(14);coords.setTextColor(MUTED);
        bar.addView(coords);
        LinearLayout row=new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        Button cancel=action("Cancel",this::finish);
        save=action("Save home",this::saveHome);
        save.setBackground(bg(GREEN,14));save.setTextColor(Color.WHITE);
        LinearLayout.LayoutParams half=new LinearLayout.LayoutParams(0,-2,1f);
        row.addView(cancel,half);
        LinearLayout.LayoutParams half2=new LinearLayout.LayoutParams(0,-2,1f);
        half2.leftMargin=dp(8);
        row.addView(save,half2);
        LinearLayout.LayoutParams rowLp=new LinearLayout.LayoutParams(-1,-2);
        rowLp.topMargin=dp(10);
        bar.addView(row,rowLp);
        page.addView(bar);
        setContentView(page);

        map.getOverlays().add(new MapEventsOverlay(this));
        GeoPoint center=YANGON;
        double zoom=12;
        if(saved!=null&&saved.containsKey("lat")){
            picked=new GeoPoint(saved.getDouble("lat"),saved.getDouble("lon"));
            center=new GeoPoint(saved.getDouble("clat",picked.getLatitude()),
                saved.getDouble("clon",picked.getLongitude()));
            zoom=saved.getDouble("zoom",16);
        }else if(prefs.contains("lat")){
            try{
                picked=new GeoPoint(Double.parseDouble(prefs.getString("lat","")),
                    Double.parseDouble(prefs.getString("lon","")));
                center=picked;zoom=16;
            }catch(NumberFormatException ignored){picked=null;}
        }
        map.getController().setZoom(zoom);
        map.getController().setCenter(center);
        showPin();
    }

    private void showPin(){
        if(pin!=null)map.getOverlays().remove(pin);
        if(zone!=null)map.getOverlays().remove(zone);
        pin=null;zone=null;
        if(picked!=null){
            zone=new Polygon(map);
            zone.setPoints(Polygon.pointsAsCircle(picked,prefs.getInt("radius",1000)));
            zone.setFillColor(0x33076954);
            zone.setStrokeColor(GREEN);
            zone.setStrokeWidth(dp(2));
            map.getOverlays().add(zone);
            pin=new Marker(map);
            pin.setPosition(picked);
            pin.setAnchor(Marker.ANCHOR_CENTER,Marker.ANCHOR_BOTTOM);
            pin.setTitle("Home");
            pin.setDraggable(true);
            pin.setOnMarkerDragListener(new Marker.OnMarkerDragListener(){
                public void onMarkerDrag(Marker m){}
                public void onMarkerDragStart(Marker m){}
                public void onMarkerDragEnd(Marker m){picked=m.getPosition();showPin();}
            });
            map.getOverlays().add(pin);
            coords.setText(String.format(Locale.US,"%.6f, %.6f",picked.getLatitude(),picked.getLongitude()));
        }else{
            coords.setText("No pin yet — tap your stop on the map.");
        }
        save.setEnabled(picked!=null);
        save.setAlpha(picked!=null?1:.45f);
        map.invalidate();
    }

    @Override public boolean singleTapConfirmedHelper(GeoPoint p){
        picked=p;showPin();return true;
    }
    @Override public boolean longPressHelper(GeoPoint p){
        picked=p;showPin();return true;
    }

    private void centerOnMe(){
        if(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED){
            requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.ACCESS_FINE_LOCATION},3);
            return;
        }
        LocationManager lm=getSystemService(LocationManager.class);
        Location best=null;
        String[] providers=Build.VERSION.SDK_INT>=31
            ?new String[]{LocationManager.FUSED_PROVIDER,LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER}
            :new String[]{LocationManager.GPS_PROVIDER,LocationManager.NETWORK_PROVIDER};
        for(String provider:providers){
            try{
                Location l=lm.getLastKnownLocation(provider);
                if(l!=null&&(best==null||l.getElapsedRealtimeNanos()>best.getElapsedRealtimeNanos()))best=l;
            }catch(IllegalArgumentException|SecurityException ignored){}
        }
        if(best==null){
            Toast.makeText(this,"No location yet. Turn on Location and try outdoors.",Toast.LENGTH_LONG).show();
            return;
        }
        map.getController().animateTo(new GeoPoint(best.getLatitude(),best.getLongitude()));
        map.getController().setZoom(16.0);
    }

    @Override public void onRequestPermissionsResult(int code,String[] names,int[] results){
        super.onRequestPermissionsResult(code,names,results);
        if(code==3&&checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED)
            centerOnMe();
    }

    private void saveHome(){
        if(picked==null||!Zone.valid(picked.getLatitude(),picked.getLongitude()))return;
        prefs.edit()
            .putString("lat",String.format(Locale.US,"%.6f",picked.getLatitude()))
            .putString("lon",String.format(Locale.US,"%.6f",picked.getLongitude()))
            .apply();
        Toast.makeText(this,"Home saved",Toast.LENGTH_SHORT).show();
        finish();
    }

    @Override protected void onSaveInstanceState(Bundle out){
        super.onSaveInstanceState(out);
        if(picked!=null){
            out.putDouble("lat",picked.getLatitude());
            out.putDouble("lon",picked.getLongitude());
            out.putDouble("clat",map.getMapCenter().getLatitude());
            out.putDouble("clon",map.getMapCenter().getLongitude());
            out.putDouble("zoom",map.getZoomLevelDouble());
        }
    }
    @Override protected void onResume(){super.onResume();map.onResume();}
    @Override protected void onPause(){super.onPause();map.onPause();}
}
