"""Build a single-file glTF 2.0 asset with a looping node and expression animation."""
import json, struct
from collections import OrderedDict
import numpy as np
from math import sin,cos,tau
from scipy.spatial.transform import Rotation
from atelier import parts,stats

# Hierarchy pivots in world space. Local mesh data is rebased on export.
pivots = OrderedDict(
    Base=(None,(0,0,0)),
    Body=('Base',(0,1.068,0)),
    ArmL=('Body',(-.174,1.343,0)), ArmR=('Body',(.174,1.343,0)),
    Head=('Body',(0,1.467,0)),
    Eyes=('Head',(0,1.548,.1)), Lashes=('Head',(0,1.548,.1)),
    LocksL=('Head',(-.1,1.58,0)),LocksR=('Head',(.1,1.58,0)),
    Hair=('Head',(0,1.56,-.1)),
    EarringL=('Head',(-.117,1.498,.036)), EarringR=('Head',(.117,1.498,.036)),
)
def write(path,texture=None):
    binary=bytearray()
    doc=dict(asset={'version':'2.0','generator':'Sitora | procedural character atelier'},
        scene=0,scenes=[{'name':'Sitora','nodes':[0]}],nodes=[],meshes=[],buffers=[],
        materials=[],accessors=[],bufferViews=[],animations=[],extensionsUsed=['KHR_materials_unlit'])
    def add(key,data):
        doc[key].append(data)
        return len(doc[key])-1
    def buf(data,target=None):
        binary.extend(bytes(-len(binary)%4))
        view={'buffer':0,'byteOffset':len(binary),'byteLength':len(data)}
        if target:view['target']=target
        binary.extend(data)
        return add('bufferViews',view)
    def array(a,fmt='f',size=3,target=None,normalized=False,bounds=False):
        a=np.asarray(a,dtype={'f':'<f4','H':'<u2','I':'<u4'}[fmt]).reshape(-1,size)
        assert np.isfinite(a).all()
        acc={'bufferView':buf(a.tobytes(),target),'count':len(a),'type':['','SCALAR','VEC2','VEC3','VEC4'][size],
            'componentType':{'f':5126,'H':5123,'I':5125}[fmt]}
        if normalized:acc['normalized']=True
        if bounds:acc.update(min=a.min(axis=0).tolist(),max=a.max(axis=0).tolist())
        return add('accessors',acc)

    def material(name,image=False):
        pbr={'metallicFactor':0.,'roughnessFactor':1.}
        if image:pbr['baseColorTexture']={'index':0}
        return add('materials',dict(name=name,pbrMetallicRoughness=pbr,doubleSided=True,extensions={'KHR_materials_unlit':{}}))
    material('Moonlight | baked silk, skin & metal')
    if texture is not None:
        doc['images']=[dict(name='Aurora',mimeType='image/png',bufferView=buf(texture))]
        doc['samplers']=[dict(wrapS=33071,wrapT=33071)]
        doc['textures']=[dict(source=0,sampler=0)]
        material('Iris | aurora',True)
    nodes={}
    for group, (parent,pivot) in pivots.items():
        if group not in parts and group not in ('Base','Body','Head'): continue
        node={'name':group,'translation':(np.array(pivot,float)-(pivots[parent][1] if parent else 0)).tolist()}
        nodes[group]=add('nodes',node)
        if parent: doc['nodes'][nodes[parent]].setdefault('children',[]).append(nodes[group])
        if group not in parts: continue
        records=parts[group]
        xyz,tri,cols,morph,uv=zip(*records)
        pos=np.vstack(xyz)
        idx=np.vstack([t+i for t,i in zip(tri,np.cumsum([0]+[len(x) for x in xyz[:-1]]))])
        # Omit degenerate triangles at poles and tapered ends.
        a,b,c=pos[idx].transpose(1,0,2)
        valid=np.linalg.norm(np.cross(b-a,c-a),axis=1)>1.e-13
        if any(m is not None for m in morph):
            target=np.vstack([m if m is not None else x for m,x in zip(morph,xyz)])
            a,b,c=target[idx].transpose(1,0,2)
            valid|=np.linalg.norm(np.cross(b-a,c-a),axis=1)>1.e-13
        idx=idx[valid]
        used,idx=np.unique(idx.flatten(),return_inverse=True)
        attr=dict(POSITION=array(pos[used]-pivot,target=34962,bounds=True))
        if uv[0] is not None:
            attr['TEXCOORD_0']=array(np.vstack(uv)[used],size=2,target=34962)
        else:
            c=np.vstack(cols)[used]
            c=np.where(c<=.04045,c/12.92,((c+.055)/1.055)**2.4)
            attr['COLOR_0']=array(np.round(np.column_stack((c,np.ones(len(c))))*65535),'H',4,34962,True)
        prim=dict(attributes=attr,indices=array(idx,'H' if len(used)<65535 else 'I',1,34963),material=int(uv[0] is not None))
        mesh={'name':group,'primitives':[prim]}
        if any(m is not None for m in morph):
            delta=np.vstack([m-x if m is not None else np.zeros_like(x) for m,x in zip(morph,xyz)])
            prim['targets']=[{'POSITION':array(delta[used],target=34962,bounds=True)}]
            mesh.update(weights=[0.0],extras={'targetNames':['Blink']})
        node['mesh']=add('meshes',mesh)
    assert all(group in nodes for group in parts),set(parts)-set(nodes)

    anim={'name':'Idle','channels':[],'samplers':[]}
    times=np.linspace(0,8,97)
    clock=array(times,size=1,bounds=True)
    def track(group,prop,keys,t=clock):
        if group not in nodes:return
        size={'translation':3,'rotation':4,'weights':1,'scale':3}[prop]
        data=array(keys,size=size)
        anim['channels'].append(dict(sampler=len(anim['samplers']),target=dict(node=nodes[group],path=prop)))
        anim['samplers'].append(dict(input=t,output=data,interpolation='LINEAR'))
    def rot(group,fn):
        if group not in nodes: return
        track(group,'rotation',Rotation.from_euler('xyz',[fn(tau*t/8) for t in times],degrees=True).as_quat())
    rot('Body',lambda a:(.55*sin(2*a),1.35*sin(a),.80*sin(a-.28)))
    track('Body','translation',[(0,1.068+.0048*sin(tau*t/4-.5),0) for t in times])
    rot('Head',lambda a:(1.1*sin(2*a-.8)-.5,4.1*sin(a-.3)+1.6*sin(2*a+.7),-2.3*cos(a+.1)+.68*sin(3*a)))
    rot('Hair',lambda a:(-1.4-.85*sin(2*a-.8),-2.5*sin(a-.52),2.6*cos(a-.58)))
    for s,tag in [(-1,'L'),(1,'R')]:
        rot('Arm'+tag,lambda a:(.9*sin(2*a+.6*s),.72*sin(a),s*.72*sin(2*a-.8)-.62*sin(a-.42)))
        rot('Locks'+tag,lambda a:(-1.3+1.5*cos(2*a-.4*s),s*2.8*sin(a),2.3*cos(a-.54)+s*1.1*sin(2*a)))
        rot('Earring'+tag,lambda a:(2*sin(2*a-.75),0,3*cos(a-.3)+2*sin(4*a+.15*s)))
    blink=np.array([(0,0),(1.78,0),(1.837,.68),(1.876,1),(1.932,1),(2,.38),(2.08,0),
        (5.23,0),(5.28,.6),(5.32,1),(5.383,1),(5.446,.44),(5.55,0),(8,0)])
    if 'Eyes' in nodes:
        tc=array(blink[:,0],size=1,bounds=True)
        track('Lashes','weights',blink[:,1],tc)
    doc['animations']=[anim]
    binary.extend(bytes(-len(binary)%4))
    doc['buffers']=[dict(byteLength=len(binary))]
    js=json.dumps(doc,separators=(',',':')).encode()
    js+=b' '*(-len(js)%4)
    with open(path,'wb') as f:
        f.write(struct.pack('<4sIIII',b'glTF',2,28+len(js)+len(binary),len(js),0x4e4f534a))
        f.write(js)
        f.write(struct.pack('<I4s',len(binary),b'BIN\0'))
        f.write(binary)
    print(stats(),sum(stats().values()),len(binary))
