// Restrict previews to bounded static PNG and ordinary JPEG headers. Browser decoding still validates the actual image.
export function inspectRaster(bytes) {
  const limit = 2 * 1024 * 1024;
  if (bytes.length < 24 || bytes.length > limit) return null;
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  const valid = (w, h) => w > 0 && h > 0 && w <= 4096 && h <= 4096 && w * h <= 8_000_000;
  if ([137,80,78,71,13,10,26,10].every((v,i)=>bytes[i]===v)) {
    if (view.getUint32(8) !== 13 || view.getUint32(12) !== 0x49484452 || bytes.length < 33) return null;
    const w=view.getUint32(16), h=view.getUint32(20);
    if (!valid(w,h)) return null;
    let pos=8, seenData=false;
    while (pos+12<=bytes.length) {
      const len=view.getUint32(pos), kind=view.getUint32(pos+4);
      if (len>bytes.length-pos-12) return null;
      if (kind===0x6163544c || kind===0x6663544c || kind===0x66644154) return null;
      if (kind===0x49444154) seenData=true;
      if (kind===0x49454e44) return len===0 && seenData && pos+12===bytes.length ? "image/png" : null;
      pos+=len+12;
    }
    return null;
  }
  if (bytes[0]!==255 || bytes[1]!==216 || bytes[bytes.length-2]!==255 || bytes[bytes.length-1]!==217) return null;
  let pos=2;
  while (pos+4<=bytes.length) {
    if(bytes[pos++]!==255) return null;
    while(pos<bytes.length && bytes[pos]===255) pos++;
    if(pos+3>bytes.length) return null;
    const marker=bytes[pos++];
    if(marker===0xda || marker===0xd9 || marker===0 || marker===0xd8) return null;
    const len=view.getUint16(pos);
    if(len<2 || pos+len>bytes.length) return null;
    if([0xc0,0xc1,0xc2].includes(marker)){
      if(len<8 || bytes[pos+2]!==8) return null;
      return valid(view.getUint16(pos+5),view.getUint16(pos+3)) ? "image/jpeg" : null;
    }
    if(marker>=0xc0 && marker<=0xcf && ![0xc4,0xc8,0xcc].includes(marker)) return null;
    pos+=len;
  }
  return null;
}

// Container identification only; the browser audio decoder remains responsible for codec validation.
export function inspectAudio(bytes) {
  if (bytes.length < 16 || bytes.length > 2 * 1024 * 1024) return null;
  const match = (at, values) => at + values.length <= bytes.length && values.every((v,i)=>bytes[at+i]===v);
  const ascii = (at, value) => match(at, Array.from(value,c=>c.charCodeAt(0)));
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  // Browser MediaRecorder WebM: verify EBML header, then parse its bounded child elements.
  if (match(0,[0x1a,0x45,0xdf,0xa3])) {
    const vint = (at, retainMarker) => {
      if (at>=bytes.length || !bytes[at]) return null;
      let n=1, mask=128;
      while (!(bytes[at]&mask)) { n++; mask>>=1; }
      if (n>4 || at+n>bytes.length) return null;
      let value=retainMarker?bytes[at]:bytes[at]&(mask-1);
      for(let i=1;i<n;i++) value=value*256+bytes[at+i];
      return {n,value};
    };
    const size=vint(4,false);
    if(!size || size.value>4096 || 4+size.n+size.value>bytes.length) return null;
    let pos=4+size.n, end=pos+size.value, webm=false;
    while(pos<end){
      const id=vint(pos,true); if(!id)return null; pos+=id.n;
      const len=vint(pos,false); if(!len)return null; pos+=len.n;
      if(pos+len.value>end)return null;
      if(id.value===0x4282){if(len.value!==4 || !ascii(pos,"webm"))return null;webm=true;}
      pos+=len.value;
    }
    return webm && match(end,[0x18,0x53,0x80,0x67]) ? "audio/webm" : null;
  }
  // Ogg Opus: first page must start a logical stream and contain the Opus identification packet.
  if (ascii(0,"OggS")) {
    if(bytes.length<47 || bytes[4]!==0 || bytes[5]!==2 || bytes[26]!==1 || bytes[27]<19 || 28+bytes[27]>bytes.length) return null;
    return ascii(28,"OpusHead") && bytes[36]===1 && bytes[37]>0 && bytes[37]<=2 ? "audio/ogg" : null;
  }
  // ISO BMFF: accept common recording brands and a bounded ftyp box.
  if(ascii(4,"ftyp")){
    const size=view.getUint32(0);
    if(size<16 || size>4096 || size>bytes.length || size%4!==0)return null;
    const brands=["M4A ","isom","iso2","iso5","iso6","mp41","mp42"];
    if(!brands.some(b=>ascii(8,b)))return null;
    let pos=size, media=false, metadata=false;
    while(pos+8<=bytes.length){
      const len=view.getUint32(pos);
      if(len<8 || len>bytes.length-pos)return null;
      if(ascii(pos+4,"mdat") && len>8)media=true;
      if(ascii(pos+4,"moov") && len>8)metadata=true;
      pos+=len;
    }
    return pos===bytes.length && media && metadata ? "audio/mp4" : null;
  }
  return null;
}

 // Identify MP4 handler types and WebM TrackType, without scanning arbitrary payload bytes.
export function inspectMedia(bytes) {
  const mime = inspectAudio(bytes);
  if (!mime || mime === "audio/ogg") return mime;
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength);
  let audio = false, video = false;
  if (mime === "audio/mp4") {
    const boxes = (start, end, visit) => {
      for (let p=start; p<end;) {
        if (end-p<8) return false;
        const n=view.getUint32(p);
        if(n<8 || n>end-p) return false;
        const type=String.fromCharCode(...bytes.subarray(p+4,p+8));
        if(visit(type,p+8,p+n)===false) return false;
        p+=n;
      }
      return true;
    };
    const ok=boxes(0,bytes.length,(t,s,e)=>t==="moov" ? boxes(s,e,(t,s,e)=>t==="trak" ? boxes(s,e,(t,s,e)=>t==="mdia" ? boxes(s,e,(t,s,e)=>{
      if(t==="hdlr"){
        if(e-s<12) return false;
        const h=view.getUint32(s+8);
        if(h===0x76696465) video=true;
        if(h===0x736f756e) audio=true;
      }
    }):true):true):true);
    if(!ok) return null;
  } else {
    const element=(p,end)=>{
      const read=(at,id)=>{
        if(at>=end || !bytes[at]) return null;
        let n=1,mask=128;
        while(!(bytes[at]&mask)){n++;mask>>=1;}
        if(n>(id?4:8)||at+n>end)return null;
        let v=id?bytes[at]:bytes[at]&(mask-1);
        let unknown=!id && v===mask-1;
        for(let i=1;i<n;i++){v=v*256+bytes[at+i];unknown=unknown&&bytes[at+i]===255;}
        return {n,v,unknown};
      };
      const id=read(p,true);if(!id)return null;
      const size=read(p+id.n,false);if(!size)return null;
      const s=p+id.n+size.n;
      if(size.unknown)return id.v===0x18538067?{id:id.v,s,e:end}:null;
      if(!Number.isSafeInteger(size.v)||size.v>end-s)return null;
      return {id:id.v,s,e:s+size.v};
    };
    const header=element(0,bytes.length);if(!header)return null;
    const segment=element(header.e,bytes.length);if(!segment||segment.id!==0x18538067)return null;
    for(let p=segment.s;p<segment.e;){
      const el=element(p,segment.e);if(!el)return null;
      if(el.id===0x1654ae6b){
        for(let q=el.s;q<el.e;){
          const track=element(q,el.e);if(!track)return null;
          if(track.id===0xae){
            for(let k=track.s;k<track.e;){
              const field=element(k,track.e);if(!field)return null;
              if(field.id===0x83 && field.e-field.s===1){
                if(bytes[field.s]===1)video=true;
                if(bytes[field.s]===2)audio=true;
              }
              k=field.e;
            }
          }
          q=track.e;
        }
        break;
      }
      p=el.e;
    }
  }
  return video ? mime.replace("audio/","video/") : audio ? mime : null;
}
