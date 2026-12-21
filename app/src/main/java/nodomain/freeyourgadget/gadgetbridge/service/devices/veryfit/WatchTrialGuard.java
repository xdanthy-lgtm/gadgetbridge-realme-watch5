// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;
import java.util.Set;
final class WatchTrialGuard {
    static boolean expected(Set<String> names,int n,String active){
        if(n!=names.size() || !names.contains(active) || (n!=9 && n!=10))return false;
        for(int i=1;i<=9;i++)if(!names.contains("cw"+i+".iwf"))return false;
        return n==9||names.contains("static_10.iwf");
    }
    static boolean canRemove(Set<String> names,int n,String active,String receipt,String original){
        return n==10 && expected(names,n,active) && active.equals(original) && !active.equals("static_10.iwf") && "ack".equals(receipt);
    }
}
