import android.os.SystemClock;
import android.view.InputDevice;
import android.view.InputEvent;
import android.view.MotionEvent;
import java.lang.reflect.Method;

/* Sends a single scoped pinch to the system-owned simulated-display preview. */
public final class OverlayPinch {
  static Object manager;
  static Method inject;
  static long down; static boolean vertical;
  static final MotionEvent.PointerProperties[] props = {new MotionEvent.PointerProperties(),new MotionEvent.PointerProperties()};
  static final MotionEvent.PointerCoords[] coords = {new MotionEvent.PointerCoords(),new MotionEvent.PointerCoords()};
  static void fire(int action,int count,float mid,float y,float half) throws Exception {
    for(int i=0;i<2;i++){float along=mid+(i==0?-half:half);coords[i].x=vertical?y:along;coords[i].y=vertical?along:y;coords[i].pressure=1;coords[i].size=1;}
    MotionEvent e=MotionEvent.obtain(down,SystemClock.uptimeMillis(),action,count,props,coords,0,0,1,1,0,0,InputDevice.SOURCE_TOUCHSCREEN,0);
    try { if(!Boolean.TRUE.equals(inject.invoke(manager,e,2))) throw new IllegalStateException("Touch rejected"); }
    finally {e.recycle();}
  }
  public static void main(String[] args) throws Exception {
    int l=Integer.parseInt(args[0]),top=Integer.parseInt(args[1]),r=Integer.parseInt(args[2]),b=Integer.parseInt(args[3]);
    if(l<0||top<0||r-l<42||b-top<42||Math.max(r-l,b-top)<180||r>8192||b>8192)throw new IllegalArgumentException("Invalid preview frame");
    Class<?> cl=Class.forName("android.hardware.input.InputManagerGlobal");
    manager=cl.getMethod("getInstance").invoke(null);inject=cl.getMethod("injectInputEvent",InputEvent.class,int.class);
    for(int i=0;i<2;i++){props[i].id=i;props[i].toolType=MotionEvent.TOOL_TYPE_FINGER;}
    vertical=b-top>r-l;
    float longSide=vertical?b-top:r-l;
    float mid=vertical?(top+b)*.5f:(l+r)*.5f,y=vertical?(l+r)*.5f:(top+b)*.55f,start=longSide*.30f,end=longSide*.085f;
    down=SystemClock.uptimeMillis();
    try {
      fire(MotionEvent.ACTION_DOWN,1,mid,y,start);
      fire(MotionEvent.ACTION_POINTER_DOWN|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),2,mid,y,start);
      for(int n=1;n<=22;n++){SystemClock.sleep(12);fire(MotionEvent.ACTION_MOVE,2,mid,y,start+(end-start)*n/22);}
      fire(MotionEvent.ACTION_POINTER_UP|(1<<MotionEvent.ACTION_POINTER_INDEX_SHIFT),2,mid,y,end);
      fire(MotionEvent.ACTION_UP,1,mid,y,end);
    } catch(Exception e){try{fire(MotionEvent.ACTION_CANCEL,2,mid,y,end);}catch(Exception ignored){}throw e;}
  }
}