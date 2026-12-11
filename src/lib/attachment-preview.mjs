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
