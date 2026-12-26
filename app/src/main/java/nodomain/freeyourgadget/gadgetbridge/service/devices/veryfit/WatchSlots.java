// SPDX-License-Identifier: AGPL-3.0-or-later
package nodomain.freeyourgadget.gadgetbridge.service.devices.veryfit;

import java.util.regex.Pattern;

final class WatchSlots {
    // Entries 0..13 belong to v5/v6. Registry count is an unsigned byte.
    static final int FIRST=14, END=255;
    static int next(int cursor,java.util.Set<Integer> registry,java.util.Set<String> pinned,int logo){
        if(registry.size()>=WatchPhotoSlots.MAX_LIST)return -1;
        for(int k=0;k<END-FIRST;k++){
            int i=FIRST+Math.floorMod(cursor-FIRST+k,END-FIRST);
            int n=id(i);
            if(n==logo || registry.contains(n) || pinned.contains(Integer.toString(n)))continue;
            boolean legacy=false;
            for(int j=0;j<FIRST;j++)if(id(j)==n)legacy=true;
            if(!legacy)return i;
        }
        return -1;
    }
    static String key(int index) { return "local.watchlab.photo.v5."+index; }
    static int id(int index) { return Math.abs(key(index).hashCode()%0x7ffe)+1; }
    static boolean reserved(int n) {
        for(int i=0;i<END;i++) if(id(i)==n)return true;
        return false;
    }
    private static final Pattern CAMERA=Pattern.compile(
        "(?iu)(?:[:;]camera(?:_with_flash)?:|📷|📸)\\uFE0F?\\s*");
    private static final Pattern LABEL=Pattern.compile(
        "(?iu)^(?:(?:envió|envio|te envió|ha enviado) (?:una )?(?:foto|imagen)|(?:foto|imagen)(?: recibida)?|sent a photo|photo)[.! ]*$");
    static String display(String text,boolean simple){
        if(text==null)return null;
        text=text.replace(":sparkling_heart:","💖").replace(":heart_decoration:","💟")
            .replace(":joy:","😂").replace(":heart:","❤️").replace(":'D","😂");
        // The Watch 5 displays tears of joy but leaves blanks for U+1F496 and U+1F49F.
        if(simple)return text.replace("💖","(corazón brillante)").replace("💟","(corazón)");
        return text.replace("💖","❤️").replace("💟","❤️");
    }
    static String clean(String body) {
        body=body.replace(":sparkling_heart:","💖").replace(":heart_decoration:","💟");
        if(body.matches("(?iu)^(?:💟\\uFE0F?\\s*)?(?:(?:te )?envió un sticker|sent a sticker|sticker)[.! ]*$"))
            return "Sticker recibido";
        if(body.matches("(?iu)^(?:envió un GIF|sent a GIF|GIF)[.! ]*$"))return "GIF recibido";
        if(body.matches("(?iu)^(?:🎤\\s*)?(?:envió una nota de voz|voice message|mensaje de voz)[.! ]*$"))return "Nota de voz recibida";
        java.util.regex.Matcher m=CAMERA.matcher(body);
        if(!m.find())return body.trim().matches("(?iu)^(?:te )?envió una (?:foto|imagen)[.! ]*$")?"Fotografía recibida":body;
        String prefix=body.substring(0,m.start());
        String caption=body.substring(m.end()).trim();
        if(!caption.isEmpty()&&LABEL.matcher(caption).matches() || caption.isEmpty()&&m.group().startsWith(":"))
            return prefix+"Fotografía recibida";
        return body.contains(":camera:")?body.replace(":camera:","📷"):body;
    }
}
