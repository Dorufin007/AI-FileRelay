package io.filerelay.ai;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.UUID;

/** Each attachment has a separate grant. Its document ID is also a usable fallback filename. */
final class DraftDocument {
    final String id, entry;
    final int target;
    private DraftDocument(String id,String entry,int target){
        this.id=id; this.entry=entry; this.target=target;
    }
    static String issue(String entry,String host,String name){
        int target=PlusService.ai(host);
        if(target<0)throw new IllegalArgumentException("Unknown draft recipient");
        UUID source=UUID.fromString(entry);
        ByteBuffer data=ByteBuffer.allocate(25);
        data.put((byte)target).putLong(source.getMostSignificantBits()).putLong(source.getLeastSignificantBits())
            .putLong(UUID.randomUUID().getLeastSignificantBits());
        String token=Base64.getUrlEncoder().withoutPadding().encodeToString(data.array());
        String safe=name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]","_").trim();
        int dot=safe.lastIndexOf('.');
        String ext=dot>0 && safe.substring(dot).matches("\\.[a-zA-Z0-9]{1,12}")?safe.substring(dot):"";
        String base=safe.substring(0,safe.length()-ext.length());
        // A client may use the decoded URI segment directly as a local filename (255 bytes).
        while(base.getBytes(StandardCharsets.UTF_8).length>180)
            base=base.substring(0,base.offsetByCodePoints(base.length(),-1));
        return (base.isEmpty()?"附件":base)+"~fr"+token+ext;
    }
    static DraftDocument parse(String id){
        if(id==null)return null;
        try{
            if(id.startsWith("draft:")){
                String[] fields=id.split(":",-1);
                if(fields.length!=4 || !fields[1].matches("[012]") || fields[2].length()!=36 || fields[3].length()!=36)return null;
                UUID.fromString(fields[2]);UUID.fromString(fields[3]);
                return new DraftDocument(id,fields[3],fields[1].charAt(0)-'0');
            }
            int start=id.lastIndexOf("~fr");
            if(start<1)return null;
            String suffix=id.substring(start+3);
            if(!suffix.matches("[A-Za-z0-9_-]{34}(?:\\.[A-Za-z0-9]{1,12})?"))return null;
            ByteBuffer data=ByteBuffer.wrap(Base64.getUrlDecoder().decode(suffix.substring(0,34)));
            int target=data.get();
            if(target<0 || target>2)return null;
            return new DraftDocument(id,new UUID(data.getLong(),data.getLong()).toString(),target);
        }catch(IllegalArgumentException invalid){return null;}
    }
    boolean accepts(String caller){return PlusService.ai(caller)==target;}
}
