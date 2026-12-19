import android.graphics.PointF;
import android.graphics.RectF;
import android.os.IBinder;
import android.util.SparseArray;
import java.util.HashMap;
import java.util.Map;

public final class DyslandTopology {
  public static void main(String[] args) throws Exception {
    if (args.length != 2) throw new IllegalArgumentException("Expected display ID and direction");
    int secondary = Integer.parseInt(args[0]);
    String side = args[1];
    if (secondary <= 0 || !side.matches("get|left|right|top|bottom")) throw new IllegalArgumentException();
    Class<?> stub = Class.forName("android.hardware.display.IDisplayManager$Stub");
    Object binder = Class.forName("android.os.ServiceManager").getMethod("getService", String.class).invoke(null, "display");
    Object dm = stub.getMethod("asInterface", IBinder.class).invoke(null, binder);
    Class<?> api = Class.forName("android.hardware.display.IDisplayManager");
    Object topology = api.getMethod("getDisplayTopology").invoke(dm);
    if (topology == null) throw new IllegalStateException("Unavailable topology");
    Class<?> tc = topology.getClass();
    SparseArray<?> bounds = (SparseArray<?>) tc.getMethod("getAbsoluteBounds").invoke(topology);
    RectF a = (RectF) bounds.get(0), b = (RectF) bounds.get(secondary);
    if (bounds.size() != 2 || a == null || b == null || ((Integer) tc.getMethod("getPrimaryDisplayId").invoke(topology)) != 0)
      throw new IllegalStateException("Expected only the tablet and the requested display");
    if (side.equals("get")) {
      System.out.println(Math.abs(b.right-a.left)<.5f?"left":Math.abs(b.left-a.right)<.5f?"right":
          Math.abs(b.bottom-a.top)<.5f?"top":Math.abs(b.top-a.bottom)<.5f?"bottom":"unavailable");
      return;
    }
    float x = side.equals("left") ? a.left-b.width() : side.equals("right") ? a.right : a.centerX()-b.width()/2;
    float y = side.equals("top") ? a.top-b.height() : side.equals("bottom") ? a.bottom : a.centerY()-b.height()/2;
    Map<Integer,PointF> positions = new HashMap<>();
    positions.put(0,new PointF(a.left,a.top));
    positions.put(secondary,new PointF(x,y));
    tc.getMethod("rearrange", Map.class).invoke(topology,positions);
    api.getMethod("setDisplayTopology",tc).invoke(dm,topology);
    System.out.println("OK");
  }
}