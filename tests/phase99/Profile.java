import com.niteowltv.player.*;
import java.util.*;
import java.util.function.IntSupplier;

class Profile{
 static void bench(String name,IntSupplier run){
   int expected=run.getAsInt();run.getAsInt();
   double[] ms=new double[7];
   for(int i=0;i<ms.length;i++){long t=System.nanoTime();int n=run.getAsInt();ms[i]=(System.nanoTime()-t)/1e6;if(n!=expected)throw new AssertionError(name);}
   System.out.println(name+" count="+expected+" ms="+Arrays.toString(ms));
 }
 public static void main(String[] args){
   var stations=new ArrayList<Station>();var guide=new HashMap<String,List<Show>>();
   long now=1796587200000L;
   for(int i=0;i<21000;i++){
     var s=new Station("Station "+i,"Sports","id"+i,"https://fixture.invalid/"+i,"","",0,"","");stations.add(s);
     s.getKey();if(i>=210)continue;
     var events=new ArrayList<Show>();
     for(int h=-12;h<12;h++){String title=h==0?"NFL: Team "+(i%30)+" vs Club "+(i%30):"Scheduled program";events.add(new Show(now+h*3600000,now+(h+1)*3600000,title,h==0?"NFL":"Sports","",""));}
     guide.put(s.getKey(),events);
   }
   var b=GameBroadcasts.INSTANCE;var air=b.candidates(stations,guide,now);
   bench("schedule candidates",()->b.candidates(stations,guide,now).size());
   bench("guide event recognition",()->b.guideEvents(air,now).size());
   bench("alternate broadcast lookup",()->MultiBroadcasts.INSTANCE.find(stations.get(0),stations,guide,List.of(),List.of(),now).size());
 }
}
