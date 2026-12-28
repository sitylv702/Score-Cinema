import org.junit.runner.*;
import org.junit.runner.notification.Failure;
import org.junit.runner.manipulation.Filter;
import java.util.*;
public class RunDay{
 public static void main(String... args) throws Exception{
   List<Class<?>> sk=new ArrayList<>();
   for(String k:args)sk.add(Class.forName("com.niteowltv.player."+k));
   Result r=new JUnitCore().run(Request.classes(sk.toArray(new Class[0])).filterWith(new Filter(){
      public boolean shouldRun(Description d){
        if(!d.isTest() || !d.getClassName().endsWith("EliteGameDayTest"))return true;
        return d.getMethodName().matches("explicitFeedOnlyAndRollback|selectionAndFullscreen|directionalCenterOrTouchSelectsWithoutRestart|dashboardCycleAndBorderlessBack|dashboardMatchesMedia3AspectAndKeepsOneSurface|sharedLiveSurfaceAndFit|media3SessionRetainsSurfaceSelectionAndItem|endOfGameDashboardAndFullscreenKeepOwnership|scoreRefreshKeepsFocusPlayerAndRecoveryTarget|sharedPlaybackMenuAndReturn|previewAndChannelOverlay");
      }
      public String describe(){return "Game Day, event routing, protection and selection";}
   }));
   for(Failure f:r.getFailures()){System.out.println("FAIL "+f.getDescription());f.getException().printStackTrace(System.out);}
   System.out.println("TOTAL "+r.getRunCount()+" FAILED "+r.getFailureCount()+" ignored "+r.getIgnoreCount());
   System.exit(r.wasSuccessful()?0:1);
 }
}
