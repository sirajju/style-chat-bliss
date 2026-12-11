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
