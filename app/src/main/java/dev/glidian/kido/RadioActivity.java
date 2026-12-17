package dev.glidian.kido;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.text.InputType;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Five-slot internet radio. Playback belongs to RadioPlaybackService, never MusicPlayer. */
public class RadioActivity extends Activity {
    private static final int BG = 0xFF050607, PANEL = 0xFF101314, AMBER = 0xFFFFB21E;
    private static final int CREAM = 0xFFF2E9D8, DIM = 0xFF8B887F, GREEN = 0xFF70D68A;
    private final List<View> stationCards = new ArrayList<>();
    private final List<Station> stations = new ArrayList<>();
    private FrameLayout root, nowPanel;
    private TextView nowName, nowState, nowHint;
    private TextView[] slotNames = new TextView[5];
    private int selected = -1;
    private String playingUrl = "", playingName = "", playbackState = "STOPPED";
    private boolean receiverRegistered;

    private static final class Station {
        String name, url;
        Station(String n, String u) { name=n; url=u; }
    }

    private final BroadcastReceiver stateReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            playingName = intent.getStringExtra(RadioPlaybackService.EXTRA_NAME);
            playingUrl = intent.getStringExtra(RadioPlaybackService.EXTRA_URL);
            playbackState = intent.getStringExtra("state");
            if (playingName == null) playingName = "";
            if (playingUrl == null) playingUrl = "";
            if (playbackState == null) playbackState = "STOPPED";
            refreshNowPlaying();
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        loadStations();
        buildUi();
        IntentFilter filter = new IntentFilter(RadioPlaybackService.ACTION_STATE);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(stateReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(stateReceiver, filter);
        receiverRegistered = true;
        requestFocus();
        startService(new Intent(this,RadioPlaybackService.class).setAction(RadioPlaybackService.ACTION_QUERY));
    }

    @Override protected void onDestroy() {
        if (receiverRegistered) unregisterReceiver(stateReceiver);
        super.onDestroy();
    }

    private void loadStations() {
        android.content.SharedPreferences p = getSharedPreferences("kido_radio", MODE_PRIVATE);
        for (int i=0;i<5;i++) {
            String n=p.getString("name_"+i, ""), u=p.getString("url_"+i, "");
            stations.add(new Station(n,u));
        }
    }

    private void saveStation(int index, String name, String url) {
        stations.set(index,new Station(name,url));
        getSharedPreferences("kido_radio",MODE_PRIVATE).edit()
                .putString("name_"+index,name).putString("url_"+index,url).apply();
        updateSlot(index);
    }

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(BG);
        setContentView(root);
        TextView title = text("放送", Kido.mincho, 54, AMBER);
        place(root,title,112,58,-1,74);
        TextView heading = text("RADIO NETWORK  //  FIVE CHANNELS", Kido.condBold, 24, CREAM);
        place(root,heading,250,82,-1,48);
        TextView hint = text("SELECT A STATION TO CONNECT", Kido.mono, 18, DIM);
        place(root,hint,250,130,-1,36);

        int left=118, top=280, width=310, gap=24;
        for (int i=0;i<5;i++) {
            final int index=i;
            FrameLayout card = new FrameLayout(this);
            card.setFocusable(true);
            card.setClickable(true);
            GradientDrawable bg = panel(false);
            card.setBackground(bg);
            TextView number=text(String.format(Locale.ROOT,"0%d",i+1),Kido.condBold,66,GREEN);
            place(card,number,22,20,-1,76);
            TextView kanji=text("放送",Kido.mincho,34,AMBER);
            place(card,kanji,22,108,-1,48);
            TextView name=text("",Kido.condBold,24,CREAM);
            name.setSingleLine(true);
            name.setEllipsize(android.text.TextUtils.TruncateAt.END);
            place(card,name,22,178,width-44,40);
            TextView url=text("",Kido.mono,14,DIM);
            url.setSingleLine(true);
            url.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
            place(card,url,22,226,width-44,32);
            TextView action=text("",Kido.mono,16,GREEN);
            place(card,action,22,278,-1,30);
            slotNames[i]=name;
            card.setTag(new View[]{name,url,action,number,kanji});
            card.setOnClickListener(v -> {
                if (stations.get(index).url.isEmpty()) editStation(index);
                else playStation(index);
            });
            card.setOnLongClickListener(v -> { editStation(index); return true; });
            card.setOnFocusChangeListener((v,has)->{
                bg.setColor(has?AMBER:PANEL);
                bg.setStroke(Kido.px(has?3:2),has?Kido.FOCUS_RIM:Kido.withAlpha(AMBER,0.35f));
                int fg=has?0xFF17120A:CREAM;
                number.setTextColor(has?0xFF17120A:GREEN);
                kanji.setTextColor(has?0xFF17120A:AMBER);
                name.setTextColor(fg);
                url.setTextColor(has?0xFF4C3B20:DIM);
                action.setTextColor(has?0xFF17120A:GREEN);
                v.animate().translationY(has?-Kido.px(8):0).setDuration(120).start();
                if(has) selected=index;
            });
            place(root,card,left+i*(width+gap),top,width,330);
            stationCards.add(card);
            updateSlot(i);
        }

        FrameLayout add = new FrameLayout(this);
        add.setFocusable(true); add.setClickable(true);
        GradientDrawable addBg=panel(false); add.setBackground(addBg);
        TextView plus=text("+",Kido.condBold,92,AMBER); plus.setGravity(Gravity.CENTER);
        place(add,plus,0,14,180,126);
        TextView addLabel=text("ADD STATION",Kido.mono,18,CREAM); addLabel.setGravity(Gravity.CENTER);
        place(add,addLabel,0,138,180,38);
        add.setOnFocusChangeListener((v,has)->{
            addBg.setColor(has?AMBER:PANEL);
            addBg.setStroke(Kido.px(has?3:2),has?Kido.FOCUS_RIM:Kido.withAlpha(AMBER,0.35f));
            plus.setTextColor(has?0xFF17120A:AMBER);
            addLabel.setTextColor(has?0xFF17120A:CREAM);
        });
        add.setOnClickListener(v -> {
            int empty=-1;
            for(int i=0;i<5;i++) if(stations.get(i).url.isEmpty()){empty=i;break;}
            if(empty>=0) editStation(empty);
            else new AlertDialog.Builder(this).setMessage("All five station slots are in use. Edit a station to replace it.")
                    .setPositiveButton("OK",null).show();
        });
        place(root,add,870,680,180,200);

        nowPanel=new FrameLayout(this);
        nowPanel.setFocusable(true); nowPanel.setClickable(true);
        GradientDrawable nowBg=panel(false); nowPanel.setBackground(nowBg);
        nowPanel.setOnFocusChangeListener((v,has)->{
            nowBg.setColor(has?AMBER:PANEL);
            nowBg.setStroke(Kido.px(has?3:2),has?Kido.FOCUS_RIM:0x665B4A2A);
            nowName.setTextColor(has?0xFF17120A:CREAM);
            nowState.setTextColor(has?0xFF4C3B20:DIM);
            nowHint.setTextColor(has?0xFF4C3B20:DIM);
        });
        nowPanel.setOnClickListener(v -> togglePlayback());
        nowPanel.setOnKeyListener((v,key,event)->false);
        View accent=new View(this); accent.setBackgroundColor(GREEN);
        place(nowPanel,accent,0,0,6,150);
        TextView tag=text("放送",Kido.mincho,20,0xFF17120A);
        tag.setBackgroundColor(GREEN); tag.setPadding(Kido.px(6),Kido.px(2),Kido.px(6),Kido.px(3));
        place(nowPanel,tag,18,12,74,30);
        TextView label=text("NOW PLAYING",Kido.condBold,18,Kido.INK);
        place(nowPanel,label,104,12,220,30);
        nowState=text("STANDBY",Kido.mincho,18,DIM); nowState.setGravity(Gravity.END);
        place(nowPanel,nowState,620,12,250,30);
        nowName=text("NO STATION CONNECTED",Kido.condBold,30,CREAM);
        place(nowPanel,nowName,18,48,850,42);
        nowHint=text("SELECT A CHANNEL  //  OK: PLAY / PAUSE",Kido.mono,17,DIM);
        place(nowPanel,nowHint,18,100,850,30);
        place(root,nowPanel,1060,690,830,150);
        TextView footer=text("KIDŌ  //  RADIO SYSTEM                                      BACK  ·  RETURN TO MAIN",Kido.mono,16,DIM);
        place(root,footer,118,1000,-1,30);
        root.setFocusableInTouchMode(true);
    }

    private void updateSlot(int i) {
        View[] v=(View[])stationCards.get(i).getTag();
        Station s=stations.get(i);
        ((TextView)v[0]).setText(s.name.isEmpty()?"EMPTY SLOT":" "+s.name.toUpperCase(Locale.ROOT));
        ((TextView)v[1]).setText(s.url);
        ((TextView)v[2]).setText(s.url.isEmpty()?"OK  //  ADD URL":"OK  //  PLAY     MENU  //  EDIT");
    }

    private void togglePlayback() {
        if (playingUrl.isEmpty()) return;
        Intent command=new Intent(this,RadioPlaybackService.class).setAction(
                playbackState.equals("PLAYING")?RadioPlaybackService.ACTION_PAUSE:RadioPlaybackService.ACTION_PLAY)
                .putExtra(RadioPlaybackService.EXTRA_NAME,playingName).putExtra(RadioPlaybackService.EXTRA_URL,playingUrl);
        if(Build.VERSION.SDK_INT>=26) startForegroundService(command); else startService(command);
    }

    private void refreshNowPlaying() {
        nowName.setText(playingName.isEmpty()?"NO STATION CONNECTED":playingName.toUpperCase(Locale.ROOT));
        nowState.setText(playbackState.equals("PLAYING")?"再生中":playbackState.equals("BUFFERING")?"BUFFERING":
                playbackState.equals("PAUSED")?"一時停止":playbackState.equals("ERROR")?"STREAM ERROR":"STANDBY");
        nowHint.setText(playbackState.equals("PLAYING")?"OK: PAUSE     BACK: RETURN TO MAIN":"OK: PLAY / RECONNECT");
    }

    private void playStation(int i) {
        Station s=stations.get(i);
        Intent command=new Intent(this,RadioPlaybackService.class).setAction(RadioPlaybackService.ACTION_PLAY)
                .putExtra(RadioPlaybackService.EXTRA_NAME,s.name).putExtra(RadioPlaybackService.EXTRA_URL,s.url);
        if(Build.VERSION.SDK_INT>=26) startForegroundService(command); else startService(command);
        selected=i;
    }

    private void editStation(int index) {
        LinearLayout fields=new LinearLayout(this); fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(Kido.px(20),Kido.px(12),Kido.px(20),Kido.px(4));
        EditText name=new EditText(this); name.setSingleLine(true); name.setHint("Station name");
        name.setText(stations.get(index).name);
        EditText url=new EditText(this); url.setSingleLine(true); url.setHint("https://.../stream.mp3");
        url.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_VARIATION_URI);
        url.setText(stations.get(index).url);
        fields.addView(name); fields.addView(url);
        AlertDialog.Builder builder=new AlertDialog.Builder(this).setTitle("ADD RADIO STATION")
                .setView(fields).setPositiveButton("SAVE",(d,w)->{
                    String n=name.getText().toString().trim(), u=url.getText().toString().trim();
                    if(n.isEmpty()||!(u.startsWith("http://")||u.startsWith("https://"))){
                        new AlertDialog.Builder(this).setMessage("Enter a station name and a valid HTTP/HTTPS stream URL.")
                                .setPositiveButton("OK",null).show();
                    } else saveStation(index,n,u);
                }).setNegativeButton("CANCEL",null);
        if(!stations.get(index).url.isEmpty()) builder.setNeutralButton("REMOVE",(d,w)->{
            String oldUrl=stations.get(index).url;
            saveStation(index,"","");
            if(playingUrl.equals(oldUrl))
                startService(new Intent(this,RadioPlaybackService.class).setAction(RadioPlaybackService.ACTION_STOP));
        });
        builder.show();
    }

    private void requestFocus() {
        for(int i=0;i<5;i++) if(!stations.get(i).url.isEmpty()){stationCards.get(i).requestFocus();return;}
        stationCards.get(0).requestFocus();
    }

    private static GradientDrawable panel(boolean focused) {
        GradientDrawable d=new GradientDrawable();
        d.setColor(focused?AMBER:PANEL);
        d.setCornerRadius(Kido.px(2));
        d.setStroke(Kido.px(focused?3:2),focused?Kido.FOCUS_RIM:0x665B4A2A);
        return d;
    }

    private TextView text(String value,Typeface face,int size,int color) {
        TextView t=new TextView(this); t.setText(value); t.setTypeface(face);
        t.setTextSize(size); t.setTextColor(color); t.setIncludeFontPadding(false); return t;
    }
    private void place(FrameLayout parent,View view,int x,int y,int w,int h) {
        FrameLayout.LayoutParams p=new FrameLayout.LayoutParams(w<0?w:Kido.px(w),h<0?h:Kido.px(h));
        p.leftMargin=Kido.px(x); p.topMargin=Kido.px(y); parent.addView(view,p);
    }

    @Override public boolean dispatchKeyEvent(KeyEvent e) {
        if(e.getAction()==KeyEvent.ACTION_DOWN && e.getRepeatCount()==0) {
            int k=e.getKeyCode();
            if(k==KeyEvent.KEYCODE_BACK){finish();return true;}
            if(k==KeyEvent.KEYCODE_MENU) {
                View f=getCurrentFocus();
                if(f!=null && stationCards.contains(f)) editStation(stationCards.indexOf(f));
                return true;
            }
            if((k==KeyEvent.KEYCODE_DPAD_CENTER||k==KeyEvent.KEYCODE_ENTER) && getCurrentFocus()==nowPanel) {
                togglePlayback();
                return true;
            }
        }
        return super.dispatchKeyEvent(e);
    }
}
