// Geometry-only LOD for a small floating character. Baked color is part of the
// simplification error. Keep the entire blink topology and animation unchanged.
const fs = require('node:fs')
const { MeshoptSimplifier } = require('meshoptimizer')

async function optimize(input, output) {
  await MeshoptSimplifier.ready
  const source = fs.readFileSync(input)
  const size = source.readUInt32LE(12)
  const gltf = JSON.parse(source.subarray(20,20+size))
  const binary = source.subarray(28+size)
  const blobs = gltf.bufferViews.map(view =>
    binary.subarray(view.byteOffset,view.byteOffset+view.byteLength))
  const read = (id, type) => {
    const data = blobs[gltf.accessors[id].bufferView]
    return new type(data.buffer,data.byteOffset,data.byteLength/type.BYTES_PER_ELEMENT)
  }
  function save(id, data, count) {
    const acc = gltf.accessors[id]
    acc.count = count
    blobs[acc.bufferView] = Buffer.from(data.buffer,data.byteOffset,data.byteLength)
  }
  for (const { name, primitives } of gltf.meshes) {
    const prim = primitives[0]
    if (prim.targets || name==='Eyes') continue
    const {POSITION, COLOR_0} = prim.attributes
    const p = read(POSITION,Float32Array)
    const c = read(COLOR_0,Uint16Array)
    // Perceptual color differences are particularly visible in deep shadows.
    const perceptual = Float32Array.from(c,value => Math.sqrt(value/65535))
    const indices = Uint32Array.from(read(prim.indices,Uint16Array))
    // Keep thin trim in register with the neck and ankle surfaces.
    const locks = new Uint8Array(p.length/3)
    for(let j=0;j<locks.length;++j) {
      const x=p[3*j], y=p[3*j+1]
      if(name==='Body' && y>.292) locks[j]=1
      if(name==='Base' && y>.084 && y<.248) locks[j]=1
      if(name==='Head' && Math.abs(x)<.09 && p[3*j+2]>.095 && y<.052) locks[j]=1
    }
    const ratio = {Head:.48,Base:.53,Body:.49,Hair:.39}[name] || .44
    const target = 3*Math.floor(indices.length*ratio/3)
    const [reduced] = MeshoptSimplifier.simplifyWithAttributes(
      indices,p,3,perceptual,4,[.55,.55,.55],locks,target,.007)
    const [remap,n] = MeshoptSimplifier.compactMesh(reduced)
    const positions = new Float32Array(n*3)
    const colors = new Uint16Array(n*4)
    const min = [Infinity,Infinity,Infinity], max = [-Infinity,-Infinity,-Infinity]
    remap.forEach((j,i)=>{
      if(j >= n) return
      for(let k=0;k<3;++k) {
        const v=p[3*i+k]
        positions[3*j+k]=v
        min[k]=Math.min(min[k],v)
        max[k]=Math.max(max[k],v)
      }
      colors.set(c.subarray(4*i,4*i+4),4*j)
    })
    Object.assign(gltf.accessors[POSITION],{min,max})
    save(POSITION,positions,n)
    save(COLOR_0,colors,n)
    save(prim.indices,Uint16Array.from(reduced),reduced.length)
  }
  let bytes=0
  const chunks=[]
  blobs.forEach((b,i)=>{
    Object.assign(gltf.bufferViews[i],{byteOffset:bytes,byteLength:b.length})
    const pad=Buffer.alloc((4-b.length%4)%4)
    chunks.push(b,pad)
    bytes+=b.length+pad.length
  })
  gltf.buffers[0].byteLength=bytes
  const json=Buffer.from(JSON.stringify(gltf))
  const padded=Buffer.concat([json,Buffer.alloc((4-json.length%4)%4,32)])
  const header=Buffer.from(source.subarray(0,20))
  header.writeUInt32LE(28+padded.length+bytes,8)
  header.writeUInt32LE(padded.length,12)
  const bin=Buffer.from(source.subarray(20+size,28+size))
  bin.writeUInt32LE(bytes)
  fs.writeFileSync(output,Buffer.concat([header,padded,bin,...chunks]))
  console.log(output,bytes,'bytes of binary payload')
}
const folder = require('node:path').resolve(__dirname, '..')
optimize(folder + '/Sitora.glb', folder + '/Sitora-mobile.glb').catch(e=>{console.error(e);process.exitCode=1})
