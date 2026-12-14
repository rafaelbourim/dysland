package com.bourim.lumapad;
import android.content.Context;
import android.content.res.Configuration;
final class IslandTheme {
    static final int OLED=0, LIGHT=1, SYSTEM=2;
    static final int INK=0xff111823, DARK_SECONDARY=0xff243140;
    static final int PAPER=0xffedf2f7, LIGHT_ACCENT=0xff315d86;
    static int choice(Context c){return c.getSharedPreferences("island.appearance",0).getInt("theme",OLED);}
    static void choose(Context c,int choice){if(choice>=OLED&&choice<=SYSTEM)c.getSharedPreferences("island.appearance",0).edit().putInt("theme",choice).apply();}
    static boolean light(Context c){return light(choice(c),c.getResources().getConfiguration().uiMode);}
    static boolean light(int choice,int uiMode){
        return choice==LIGHT||choice==SYSTEM&&(uiMode&Configuration.UI_MODE_NIGHT_MASK)==Configuration.UI_MODE_NIGHT_NO;
    }
}
