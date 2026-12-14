package com.bourim.lumapad;
import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;

public class RemoteActivity extends Activity {
  @Override protected void onCreate(Bundle b){
    super.onCreate(b);
    startActivity(new Intent(this,app.luma.remote.MonitorActivity.class));
    finish();
  }
}
