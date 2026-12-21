"""Micro-mesh utilities. Dimensions in meters, Y up. Palette in sRGB."""
from math import *
from functools import lru_cache
import numpy as np

INK, NAVY, INDIGO, TEAL, MINT = '#1b1637', '#30305c', '#494682', '#1ec6bf', '#97ffec'
GOLD, LIGHTGOLD, IVORY, SKIN, ROSE, WHITE = '#ffbe61', '#fff0ab', '#fff4e6', '#ffcfb9', '#ee877e', '#ffffff'

@lru_cache(None)
def _rgb(a):
    return np.frombuffer(bytes.fromhex(a.lstrip('#')),np.uint8).astype(float)/255.

def rgb(a):
    return _rgb(a) if isinstance(a,str) else np.asarray(a,float)

def mix(a,b,t):
    return rgb(a)*(1-t)+rgb(b)*t

def rotX(a):
    return np.array([[1,0,0],[0,cos(a),-sin(a)],[0,sin(a),cos(a)]])
def rotY(a):
    return np.array([[cos(a),0,sin(a)],[0,1,0],[-sin(a),0,cos(a)]])
def rotZ(a):
    return np.array([[cos(a),-sin(a),0],[sin(a),cos(a),0],[0,0,1]])

def norm(a):
    return a/np.maximum(1.e-15,np.linalg.norm(a,axis=-1,keepdims=True))

def spline(points,t):
    n=len(points)-1
    s=max(0,min(1,t))*n
    j=min(int(s),n-1)
    f=s-j
    p,q,r,h=(np.asarray(points[max(0,min(n,i))]) for i in range(j-1,j+3))
    return q+0.5*f*((r-p)+f*((2*p-5*q+4*r-h)+f*(3*(q-r)-p+h)))

parts={}
def stats():
    return {k:sum(len(p[1]) for p in v) for k,v in parts.items()}

def mesh(vertices,faces,color,colors=None,group='Body',shade=1.,shine=0.,label='',morph=None,uv=None):
    verts=np.asarray(vertices,float)
    if colors is None:
        if isinstance(color,str) or (len(color)==3 and np.isscalar(color[0]) and not isinstance(color[0],str)):
            col=np.broadcast_to(rgb(color),verts.shape)
        else:
            colors=color
    if colors is not None:
        col=np.array([rgb(c) for c in colors])
    tri=[]
    for f in faces:
        for i in range(2,len(f)):
            tri.append([f[0],f[i-1],f[i]])
    idx=np.array(tri)
    a,b,c=verts[idx].transpose(1,0,2)
    n=np.zeros_like(verts)
    face_normals=norm(np.cross(b-a,c-a))
    for s in idx.T:
        np.add.at(n,s,face_normals)
    n=norm(n)
    # Soft painted ramp with a warm key and a cooler bounce along the edge.
    key=n@norm(np.array([-.38,.74,.58]))
    d=np.clip((key+.08)*2.5,0,1)
    luma=(.74+.11*key+.125*d+.06*np.maximum(0,key))
    luma+=.05*np.maximum(0,-n[:,1])
    cool=(1-luma)[:,None]*np.array([.12,.1,-.23])
    rim=(1-np.abs(n[:,2]))**4
    light=luma[:,None]-cool
    spec=np.maximum(0,n@norm(np.array([-.28,.49,.82])))**20
    second=np.maximum(0,n@norm(np.array([.78,.4,-.47])))**16
    col=col*(1+shade*(light-1))+shade*rim[:,None]*[.035,.055,.095]+shine*(spec+.7*second+.24*rim)[:,None]*[.40,.38,.32]
    parts.setdefault(group,[]).append((verts,idx,np.clip(col,0,1),morph,uv))

def surface(fn,nu,nv,color,wrap=False,**kw):
    w=nu if wrap else nu+1
    pairs=[(i/nu,j/nv) for j in range(nv+1) for i in range(w)]
    verts=[fn(u,v) for u,v in pairs]
    cols=[color(u,v) for u,v in pairs] if callable(color) else None
    for k in ['morph','uv']:
        if callable(kw.get(k)):
            kw[k]=np.array([kw[k](u,v) for u,v in pairs])
    faces=[]
    for j in range(nv):
        for i in range(nu):
            a=j*w+i
            b=j*w+(i+1)%w
            faces.append((a,b,b+w,a+w))
    mesh(verts,faces,color,colors=cols,**kw)

def ell(center,radii,color,n=16,m=10,rot=None,**kw):
    mat=np.diag(radii)
    if rot is not None: mat=rot@mat
    def at(u,v):
        a=u*tau
        b=(v-.5)*pi
        return center+mat@[sin(a)*cos(b),sin(b),cos(a)*cos(b)]
    surface(at,n,m,color,True,**kw)

def loft(rings,color,n=32,steps=2,**kw):
    @lru_cache(None)
    def ring(v):
        return spline(rings,v)
    def at(u,v):
        y,rx,rz,cx,cz=ring(v)
        return cx+rx*sin(tau*u),y,cz+rz*cos(tau*u)
    surface(at,n,steps*(len(rings)-1),color,True,**kw)

def tube(points,radius,color,sides=6,steps=1,closed=False,**kw):
    path=np.asarray(points,float)
    if closed: path=np.concatenate([path,path[:1]])
    m=(len(path)-1)*steps
    if not np.isscalar(radius):
        rr=np.asarray(radius,float)
        if closed: rr=np.r_[rr,rr[0]]
        radii=np.array([spline(rr,i/m) for i in range(m+1)])
    else: radii=np.full(m+1,radius)
    if steps>1: path=np.array([spline(path,i/m) for i in range(m+1)])
    t=norm(np.gradient(path,axis=0))
    if closed: t[0]=t[-1]=norm(path[1]-path[-2])
    side=norm(np.cross(np.eye(3)[np.argmin(np.abs(t[0]))],t[0]))
    frames=[]
    for axis in t:
        side=norm(side-axis*np.dot(side,axis))
        frames.append(side)
    frames=np.array(frames)
    if closed:
        angle=atan2(np.dot(np.cross(frames[-1],frames[0]),t[0]),np.dot(frames[-1],frames[0]))
        a=angle*np.linspace(0,1,m+1)[:,None]
        frames=frames*np.cos(a)+np.cross(t,frames)*np.sin(a)
    b=np.cross(t,frames)
    def at(u,v):
        j=round(v*m)
        return path[j]+radii[j]*(cos(tau*u)*frames[j]+sin(tau*u)*b[j])
    surface(at,sides,m,color,True,**kw)

def star(center,radius,color,ratio=.35,depth=.003,points=4,angle=0,**kw):
    vs=[np.array(center)+[0,0,i*depth] for i in [1,-1]]
    fs=[]
    for i in range(2*points):
        a=angle+i*pi/points
        r=radius*(ratio if i%2 else 1)
        vs.append(np.array(center)+[-sin(a)*r,cos(a)*r,0])
        j=(i+1)%(2*points)+2
        fs.extend([(0,i+2,j),(1,j,i+2)])
    mesh(vs,fs,color,**kw)
