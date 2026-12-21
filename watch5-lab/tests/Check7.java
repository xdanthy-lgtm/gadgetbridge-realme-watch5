package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;
import java.nio.file.*;
import java.util.*;
import nodomain.freeyourgadget.gadgetbridge.devices.veryfit.VeryFitPacker;
public class Check7 {
 static int checks;
 static void check(boolean x){checks++;if(!x)throw new AssertionError(checks);}
 public static void main(String[]args)throws Exception{
  Set<String> names=new HashSet<>();
  for(int i=1;i<=9;i++)names.add("cw"+i+".iwf");
  String copy="static_10.iwf";
  for(String active:new HashSet<>(names)){
   check(WatchTrialGuard.expected(names,9,active));
   check(!WatchTrialGuard.canRemove(names,9,active,"ack",active));
   names.add(copy);
   check(WatchTrialGuard.canRemove(names,10,active,"ack",active));
   check(!WatchTrialGuard.canRemove(names,10,active,"started",active));
   check(!WatchTrialGuard.canRemove(names,10,copy,"ack",active));
   for(String other:names)check(WatchTrialGuard.canRemove(names,10,other,"ack",active)==active.equals(other));
   names.remove(active);names.add("alien.iwf");
   check(!WatchTrialGuard.canRemove(names,10,active,"ack",active));
   names.remove("alien.iwf");names.add(active);names.remove(copy);
  }
  for(int k=0;k<8;k++){
   byte[] raw=Files.readAllBytes(Path.of("gadgetbridge/app/src/main/assets/watch5/card"+k+".iwf"));
   check(Arrays.equals(raw,VeryFitPacker.unpack(VeryFitPacker.pack(raw))));
  }
  Set<Integer> registry=new HashSet<>();Set<String> pins=new HashSet<>();
  for(int k=0;k<14;k++)registry.add(WatchSlots.id(k));
  int next=14;
  for(int k=0;k<128;k++){
   int index=WatchSlots.next(next,registry,pins,1);
   check(index>=14);
   int id=WatchSlots.id(index);
   check(!registry.contains(id) && pins.add(""+id));
   next=index+1;
  }
  int candidate=WatchSlots.next(255,registry,pins,1);
  check(candidate>=14 && candidate!=14);
  pins.remove(""+WatchSlots.id(14));
  check(WatchSlots.next(255,registry,pins,1)==14);
  registry.add(WatchSlots.id(14));check(WatchSlots.next(255,registry,pins,1)!=14);
  check(WatchSlots.display("Test :sparkling_heart: :heart_decoration: :'D",false).equals("Test ❤️ ❤️ 😂"));
  check(WatchSlots.clean("📷 Envió una foto").equals("Fotografía recibida"));
  System.out.println(checks+" checks passed");
 }
}
