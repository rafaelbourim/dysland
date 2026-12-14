package com.bourim.lumapad;

import android.animation.ValueAnimator;
import android.content.Intent;
import android.os.Looper;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.time.Duration;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ServiceController;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowSettings;
import org.robolectric.util.ReflectionHelpers;
import org.robolectric.util.ReflectionHelpers.ClassParameter;

@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE)
public class LyricVisualSmoke {
    private ServiceController<IslandService> owner;
    private IslandService service;
    private View shell;
    private FrameLayout lane;
    private float density;

    @Before public void mount(){
        ShadowSettings.setCanDrawOverlays(true);
        owner=Robolectric.buildService(IslandService.class).create();service=owner.get();
        service.onStartCommand(new Intent(RuntimeEnvironment.getApplication(),IslandService.class),0,1);
        Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(30));
        Assert.assertTrue(IslandService.isRunning());
        shell=ReflectionHelpers.getField(service,"mediaShell");
        lane=ReflectionHelpers.getField(service,"wordLane");
        density=service.getResources().getDisplayMetrics().density;
        ReflectionHelpers.callInstanceMethod(service,"toggleExpanded");
        end("morph");
    }
    @After public void unmount(){owner.destroy();scale(1f);}

    private void scale(float speed){
        ReflectionHelpers.callStaticMethod(ValueAnimator.class,"setDurationScale",ClassParameter.from(float.class,speed));
    }
    private void layout(int widthDp){
        int w=Math.round(widthDp*density);
        shell.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        shell.layout(0,0,w,shell.getMeasuredHeight());
    }
    private void rows(String[] text,long at){
        ReflectionHelpers.callInstanceMethod(service,"setLyrics",ClassParameter.from(String[].class,text),
                ClassParameter.from(long.class,at));
    }
    private void reserved(boolean reserve){
        ReflectionHelpers.callInstanceMethod(service,"setLyricColumn",ClassParameter.from(boolean.class,reserve));
    }
    private ValueAnimator anim(String key){return ReflectionHelpers.getField(service,key);}
    private void end(String key){ValueAnimator a=anim(key);if(a!=null)a.end();}
    private int leftInShell(View v){
        int x=v.getLeft();
        while(v.getParent() instanceof View&&v.getParent()!=shell){v=(View)v.getParent();x+=v.getLeft();}
        return x;
    }

    @Test public void leftAndRightDoNotOverlapAtCompactAndTabletSizes(){
        ImageButton spotify=ReflectionHelpers.getField(service,"spotifyButton");
        ImageButton monitor=ReflectionHelpers.getField(service,"pcButton");
        spotify.setVisibility(View.VISIBLE);monitor.setVisibility(View.VISIBLE);
        rows(new String[]{"Um verso anterior que ocupa toda a coluna e segue longe","Verso em destaque","Verso seguinte"},1000);
        end("lyricPresence");end("lyricColumnMotion");
        for(int dp:new int[]{274,354,452,720}){
            layout(dp);
            Assert.assertTrue(lane.getWidth()>40*density);
            Assert.assertTrue(leftInShell(lane)+lane.getWidth()+4*density<=leftInShell(spotify));
            Assert.assertEquals(leftInShell(spotify),leftInShell(monitor));
            Assert.assertTrue(spotify.getBottom()<=monitor.getTop());
            Assert.assertEquals(Math.round(48*density),spotify.getWidth());
            Assert.assertTrue(leftInShell(spotify)+spotify.getWidth()<=shell.getWidth());
        }
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void stackUsesOneGapEvenWhenTheActiveLyricWraps(){
        rows(new String[]{"Linha anterior","Um verso grande que precisa de duas linhas para ser lido do começo ao fim","Linha seguinte"},1000);
        end("lyricPresence");end("lyricColumnMotion");
        TextView first=ReflectionHelpers.getField(service,"lyricPrevious");
        TextView middle=ReflectionHelpers.getField(service,"lyrics");
        TextView last=ReflectionHelpers.getField(service,"lyricNext");
        for(int dp:new int[]{320,452}){
            layout(dp);
            Assert.assertEquals(Math.round(6*density),middle.getTop()-first.getBottom());
            Assert.assertEquals(Math.round(6*density),last.getTop()-middle.getBottom());
            Assert.assertTrue(middle.getLineCount()>=2);
            Assert.assertEquals(middle.length(),middle.getLayout().getLineEnd(middle.getLineCount()-1));
            for(int i=0;i<middle.getLineCount();i++)Assert.assertEquals(0,middle.getLayout().getEllipsisCount(i));
            Assert.assertTrue(first.getTop()>=0&&last.getBottom()<=lane.getHeight());
        }
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void keepsAllCharactersOfThreeLongVerses() {
        String[] headings={
            "O verso anterior precisa aparecer por inteiro quando a coluna estreita acompanha cada palavra",
            "Mesmo quando o verso principal passa de duas linhas, o final da frase deve continuar legível, sem reticências na coluna de letras",
            "O próximo verso também quebra, ganha espaço e mantém a margem uniforme até a passagem seguinte"};
        rows(headings,1000);end("lyricPresence");end("lyricColumnMotion");
        for(int dp:new int[]{320,452,720}){
            layout(dp);
            TextView[] verses={ReflectionHelpers.getField(service,"lyricPrevious"),ReflectionHelpers.getField(service,"lyrics"),ReflectionHelpers.getField(service,"lyricNext")};
            int last=-1;
            for(int k=0;k<3;k++){
                TextView v=verses[k];Assert.assertEquals(headings[k],v.getText().toString());
                Assert.assertEquals(headings[k].length(),v.getLayout().getLineEnd(v.getLineCount()-1));
                for(int i=0;i<v.getLineCount();i++)Assert.assertEquals(0,v.getLayout().getEllipsisCount(i));
                if(last>=0)Assert.assertEquals(Math.round(6*density),v.getTop()-last);
                last=v.getBottom();
            }
            Assert.assertTrue("stack not clipped at "+dp+"dp: "+last+" of "+lane.getMeasuredHeight(),last<=lane.getMeasuredHeight());
        }
    }

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void lyricArrivalNeverResizesTheExpandedWindow(){
        android.view.WindowManager.LayoutParams bounds=ReflectionHelpers.callInstanceMethod(service,"layout");
        Assert.assertTrue(bounds.height>0);
        Assert.assertEquals(android.view.Gravity.TOP|android.view.Gravity.CENTER_HORIZONTAL,bounds.gravity);
        int cap=Math.round((service.getResources().getConfiguration().screenWidthDp-24)*density);
        Assert.assertEquals(Math.min(Math.min(cap,Math.round(386*density)),
                ((NotificationPeek)ReflectionHelpers.getField(service,"notices")).islandWidthLimit()),bounds.width);
        layout(386);
        int height=shell.getMeasuredHeight();
        Assert.assertEquals(bounds.height,height);
        window("pending",null,-1);
        layout(386);
        Assert.assertEquals(height,shell.getMeasuredHeight());
        String phrase="Verso comprido que chega de repente e precisa caber inteiro em uma cápsula de tamanho constante";
        window("pending",new String[]{phrase,phrase,phrase,"1"},1000);
        ValueAnimator slide=anim("lyricColumnMotion");
        for(int ms:new int[]{0, 20, 55, 120, 220, 280}){
            if(slide!=null)slide.setCurrentPlayTime(ms);
            layout(386);
            Assert.assertEquals(height,shell.getMeasuredHeight());
            android.view.WindowManager.LayoutParams after=ReflectionHelpers.callInstanceMethod(service,"layout");
            Assert.assertEquals(bounds.height,after.height);
            Assert.assertEquals(bounds.width,after.width);
            View overlay=ReflectionHelpers.getField(service,"pill");
            int w=after.width,h=after.height;
            overlay.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
            overlay.layout(0,0,w,h);
            android.graphics.Bitmap image=android.graphics.Bitmap.createBitmap(w+16,h+16,android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas canvas=new android.graphics.Canvas(image);
            canvas.translate(8,8);overlay.draw(canvas);
            for(int x=0;x<w+16;x++){
                Assert.assertEquals(0,image.getPixel(x,3));
                Assert.assertEquals(0,image.getPixel(x,h+12));
            }
            Assert.assertEquals(0,image.getPixel(8,8));
            Assert.assertEquals(255,android.graphics.Color.alpha(image.getPixel(w/2+8,h/2+8)));
            image.recycle();
        }
        end("lyricPresence");end("lyricColumnMotion");
        Assert.assertTrue(LyricMotionStyle.SECONDARY_BLUR_Y>=2.5f);
    }

    @Test public void fallbackReturnsPlayerWidthThenLateArrivalGrowsItBack(){
        layout(452);
        LinearLayout row=(LinearLayout)lane.getParent();
        View media=row.getChildAt(0);
        int full=media.getWidth();
        Assert.assertEquals(0f,((LinearLayout.LayoutParams)lane.getLayoutParams()).weight,0f);
        rows(new String[]{"Antes","Agora","Depois"},1000);
        ValueAnimator arrival=anim("lyricColumnMotion");
        Assert.assertNotNull(arrival);
        arrival.setCurrentPlayTime(130);
        float mid=((LinearLayout.LayoutParams)lane.getLayoutParams()).weight;
        Assert.assertTrue(mid>0&&mid<1);
        end("lyricColumnMotion");end("lyricPresence");layout(452);
        Assert.assertTrue(media.getWidth()<full);
        rows(null,-1);reserved(false);
        ValueAnimator leaving=anim("lyricColumnMotion");
        Assert.assertNotNull(leaving);
        leaving.setCurrentPlayTime(120);
        mid=((LinearLayout.LayoutParams)lane.getLayoutParams()).weight;
        Assert.assertTrue(mid>0&&mid<1);
        end("lyricPresence");end("lyricColumnMotion");layout(452);
        Assert.assertEquals(View.GONE,lane.getVisibility());
        Assert.assertEquals(full,media.getWidth());
    }

    private float center(TextView v){return (v.getTop()+v.getBottom())*.5f+v.getTranslationY();}

    @org.robolectric.annotation.GraphicsMode(org.robolectric.annotation.GraphicsMode.Mode.NATIVE)
    @Test public void matchingVerseMovesFromItsExactOldPositionForwardAndBack(){
        rows(new String[]{"Antes","Agora","Depois com um verso mais longo que muda de altura ao ganhar destaque"},1000);
        end("lyricColumnMotion");end("lyricPresence");layout(386);
        TextView previous=ReflectionHelpers.getField(service,"lyricPrevious");
        TextView active=ReflectionHelpers.getField(service,"lyrics");
        TextView next=ReflectionHelpers.getField(service,"lyricNext");
        float oldCurrent=center(active), oldNext=center(next);
        String nextVerse=next.getText().toString();
        rows(new String[]{"Agora",nextVerse,"Final"},2000);
        ValueAnimator motion=anim("lyricMotion");
        Assert.assertNotNull(motion);
        motion.setCurrentPlayTime(0);layout(386);
        Assert.assertEquals(oldNext,center(active),.01f);
        Assert.assertEquals(oldCurrent,center(previous),.01f);
        float first=center(active);
        motion.setCurrentPlayTime(78);float mid=center(active);
        motion.setCurrentPlayTime(165);float late=center(active);
        Assert.assertTrue(first>mid&&mid>late);
        Assert.assertTrue(ReflectionHelpers.<Float>getField(active,"ry")>0f);
        motion.end();
        Assert.assertEquals(0f,active.getTranslationY(),0f);
        Assert.assertEquals(0f,ReflectionHelpers.<Float>getField(active,"ry"),.01f);
        Assert.assertTrue(ReflectionHelpers.<Float>getField(previous,"ry")>density);
        float settledLeft=center(previous);
        rows(new String[]{"Antes","Agora",nextVerse},1000);
        motion=anim("lyricMotion");motion.setCurrentPlayTime(0);layout(386);
        Assert.assertEquals(settledLeft,center(active),.01f);
        motion.setCurrentPlayTime(78);mid=center(active);
        motion.setCurrentPlayTime(165);late=center(active);
        Assert.assertTrue(settledLeft<mid&&mid<late);
        motion.end();Assert.assertEquals(0f,active.getTranslationY(),0f);
    }

    @Test public void wordsDoNotShiftTheLayoutWhileTheCapsuleOpens(){
        ReflectionHelpers.callInstanceMethod(service,"toggleExpanded");end("morph");
        ReflectionHelpers.callInstanceMethod(service,"toggleExpanded");
        Assert.assertTrue(ReflectionHelpers.<Boolean>getField(service,"openingShell"));
        ValueAnimator expansion=anim("morph");
        for(int ms:new int[]{25,140,280,390}){
            expansion.setCurrentPlayTime(ms);
            rows(new String[]{"Anterior","Refrão já carregado","Seguinte"},1000);
            Assert.assertEquals(0f,weight(),.001f);
            Assert.assertNull(anim("lyricMotion"));
        }
        end("morph");
        Assert.assertFalse(ReflectionHelpers.<Boolean>getField(service,"openingShell"));
        rows(new String[]{"Anterior","Refrão já carregado","Seguinte"},1000);
        end("lyricColumnMotion");end("lyricPresence");
        Assert.assertEquals(1f,weight(),.001f);
    }

    @Test public void reducedMotionJumpsToReadableSettledState(){
        scale(0f);
        Assert.assertFalse(ValueAnimator.areAnimatorsEnabled());
        layout(354);
        rows(new String[]{"Antes","Agora","Depois"},1000);
        rows(new String[]{"Agora","Depois","Final"},2000);
        TextView active=ReflectionHelpers.getField(service,"lyrics");
        Assert.assertEquals("Depois",active.getText().toString());
        Assert.assertEquals(1f,active.getAlpha(),0f);
        Assert.assertEquals(0f,active.getTranslationX(),0f);
        Assert.assertNull(anim("lyricMotion"));Assert.assertNull(anim("lyricColumnMotion"));
        rows(null,-1);reserved(false);layout(354);
        Assert.assertEquals(View.GONE,lane.getVisibility());
    }

    private void window(String track,String[] rows,long pos){
        ReflectionHelpers.callInstanceMethod(service,"syncLyricWindow",
                ClassParameter.from(String.class,track),ClassParameter.from(String[].class,rows),
                ClassParameter.from(long.class,pos));
    }
    private float weight(){return ((LinearLayout.LayoutParams)lane.getLayoutParams()).weight;}
    private String[] tracked(String active){return new String[]{"Antes",active,"Depois","1"};}

    @Test public void noSpaceUntilPendingOnlineLookupProvidesActualWords(){
        layout(452);
        View controls=((LinearLayout)lane.getParent()).getChildAt(0);
        int centered=controls.getWidth();
        for(int polls=0;polls<30;polls++){
            window("track.pending",null,-1);
            Assert.assertEquals(0f,weight(),0f);
            Assert.assertEquals(View.GONE,lane.getVisibility());
            Assert.assertNull(anim("lyricColumnMotion"));
        }
        window("track.pending",new String[]{"","","","-1"},5000);
        Assert.assertEquals(0f,weight(),0f);
        Assert.assertEquals(centered,controls.getWidth());
        window("track.pending",tracked("Chegou letra real"),6000);
        Assert.assertEquals(0f,weight(),.001f);
        ValueAnimator advance=anim("lyricColumnMotion");
        Assert.assertNotNull(advance);
        advance.setCurrentPlayTime(90);
        Assert.assertTrue(weight()>0f&&weight()<1f);
        end("lyricPresence");end("lyricColumnMotion");
        Assert.assertEquals(1f,weight(),.001f);
        Assert.assertEquals(1f,lane.getAlpha(),.001f);
    }

    @Test public void oldTrackFadesThenCentersWithoutAnEmptyOffsetWhilePending(){
        layout(452);
        window("track.old",tracked("Antiga"),2000);
        end("lyricColumnMotion");end("lyricPresence");
        window("track.next",null,-1);
        TextView active=ReflectionHelpers.getField(service,"lyrics");
        Assert.assertEquals("Antiga",active.getText().toString());
        ValueAnimator fade=anim("lyricPresence");
        fade.setCurrentPlayTime(100);
        Assert.assertTrue(lane.getAlpha()>0f&&lane.getAlpha()<1f);
        Assert.assertEquals(1f,weight(),0f);
        fade.end();
        ValueAnimator slide=anim("lyricColumnMotion");
        Assert.assertNotNull(slide);
        slide.setCurrentPlayTime(150);
        float before=weight();
        Assert.assertTrue(before>0&&before<1);
        window("track.next",tracked("Chegada durante o movimento"),3500);
        Assert.assertEquals(before,weight(),.002f);
        end("lyricColumnMotion");end("lyricPresence");
        Assert.assertEquals(1f,weight(),.002f);
        Assert.assertEquals("Chegada durante o movimento",active.getText().toString());
    }

    @Test public void fastCachedNextTrackFadesWithoutMovingThePlayer(){
        layout(452);
        window("track.old",tracked("Antiga"),2000);
        end("lyricColumnMotion");end("lyricPresence");
        window("track.cached",null,-1);
        anim("lyricPresence").setCurrentPlayTime(110);
        window("track.cached",tracked("Nova"),3500);
        Assert.assertNull(anim("lyricColumnMotion"));
        end("lyricPresence");
        Assert.assertNull(anim("lyricColumnMotion"));
        Assert.assertEquals(1f,weight(),0f);
        end("lyricPresence");
        TextView active=ReflectionHelpers.getField(service,"lyrics");
        Assert.assertEquals("Nova",active.getText().toString());
        Assert.assertEquals(1f,lane.getAlpha(),.001f);
    }

    @Test public void reducedMotionCentersPendingAndOpensOnlyOnARealWindow(){
        scale(0f);layout(452);
        window("track.a",null,-1);
        Assert.assertEquals(0f,weight(),0f);
        window("track.a",tracked("Sua vez"),2000);
        Assert.assertEquals(1f,weight(),0f);
        window("track.b",null,-1);
        Assert.assertEquals(0f,weight(),0f);
        Assert.assertEquals(View.GONE,lane.getVisibility());
        Assert.assertNull(anim("lyricColumnMotion"));Assert.assertNull(anim("lyricPresence"));
    }

    @Test public void artImageSoftensOnlyExpandedCover(){
        Assert.assertEquals(255,LyricMotionStyle.artImageAttenuation(0,1));
        Assert.assertEquals(255,LyricMotionStyle.artImageAttenuation(1,0));
        Assert.assertEquals(219,LyricMotionStyle.artImageAttenuation(1,1));
        for(int n=0;n<=10;n++){
            int alpha=LyricMotionStyle.artImageAttenuation(1,n/10f);
            Assert.assertTrue(alpha>=219&&alpha<=255);
        }
    }
}
