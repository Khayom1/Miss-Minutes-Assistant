"""Sitora's sculpted head, painted eyes, expression shapes and jewelry."""
from atelier import *
from scipy.interpolate import PchipInterpolator
from functools import lru_cache
from PIL import Image
import io

# Cross-sections of the head. Dimensions are in millimetres relative to y=1.5 m.
profile=np.array([
    [-65, 1, 78,79],[-63,15,66,94],[-57,29,36,101],
    [-49,43,0,105],[-42,57,-30,108],[-30,73,-56,110],
    [-17,87,-77,111],[-2,100,-95,111],[10,106,-107,111],
    [24,111,-117,110],[44,114,-129,109],[65,116,-134,111],
    [91,117,-133,112],[113,115,-127,110],[136,108,-118,105],
    [157,95,-104,96],[178,76,-85,76],[194,52,-61,51],
    [203,32,-42,33],[208,2,-11,-8]
]).T
sections=PchipInterpolator(profile[0],profile[1:],axis=1)
@lru_cache(10000)
def section(y):
    return sections(max(-65,min(208,y)))
def g(a,b):
    return exp(-(a/b)**2)
def clamp(x):
    return max(0,min(x,1))
def features(x,y):
    return (14*g(x,8.2)*g(y-7,8.8)+6*g(x,10)*g(y-23,25)
        +2.7*g(x,15)*g(y-5,6)+4.8*g(x,23)*g(y+19,12)
        +4.5*g(abs(x)-55,24)*g(y-14,17)-4*g(abs(x)-54,30)*g(y-44,20)
        +2*g(x,16)*g(y+52,9))
def skin_z(x,y):
    w,b,f=section(y)
    return (b+f)/2+(f-b)/2*max(0,1-(abs(x)/w)**2.32)**.5+features(x,y)
def point(x,y,z):
    return np.array([x,y+1500,z])*.001
def on_face(x,y,lift=.9):
    return point(x,y,skin_z(x,y)+lift)
def skin_tone(x,y):
    # Foundation, makeup and occlusion around the eyes and fringe.
    c=mix('#ffede0','#f7aa9e',.22+.23*g(y-6,28)*g(abs(x)-55,32))
    c=mix(c,'#ef6770',.36*g(abs(x)-61,23)*g(y-11,12)+.3*g(x,10)*g(y-6,8))
    c=mix(c,'#b05766',.47*g(abs(x)-57,30)*g(y-59,13))
    c=mix(c,'#f48b8a',.25*g(x,20)*g(y+22,7))
    c=mix(c,'#c77177',.46*max(clamp((abs(x)-74)/35),clamp((y-65)/38)))
    return c
def head():
    rows=np.unique(np.r_[-65,-64,-61,-57,-51,-45,-40,-36,-32,-29,np.arange(-26,33,2.5),np.arange(35,92,4),np.arange(96,194,7),194,201,206,208])
    def xy(u,v):
        a=(u-.5)*tau
        y=rows[round(v*(len(rows)-1))]
        return section(y)[0]*sin(a),y,cos(a)
    def at(u,v):
        x,y,t=xy(u,v)
        if t>=0:return on_face(x,y,0)
        _,b,f=section(y)
        return point(x,y,(b+f)/2+t*(f-b)/2)
    surface(at,96,len(rows)-1,lambda u,v:skin_tone(*xy(u,v)[:2]),True,group='Head',shade=.45)
    # Neck turns into the bottom of the jaw. Warm shadow below the chin.
    loft([(1.362,.061,.057,0,0),(1.396,.048,.046,0,0),(1.434,.044,.044,0,-.001),(1.484,.052,.052,0,.001)],
         lambda u,v:mix('#ffccae','#bc5862',clamp(.14+v*.7)),n=24,group='Body',shade=.55)
    for s in [-1,1]:
        ell(point(111*s,12,2),(.018,.033,.016),SKIN,rot=rotZ(-s*.29),group='Head')
        ell(point(117*s,12,14),(.010,.022,.0045),'#dc8380',rot=rotZ(-s*.29),group='Head',shade=.45)
        tube([point(s*x,y,z) for x,y,z in [(115,2,19),(114,17,17),(121,26,16),(125,17,16),(119,8,18)]],
            [.0007,.0027,.0029,.002,.0004],SKIN,steps=3,group='Head')

def eye_bounds(u):
    curve=max(0,sin(pi*u))**.68
    return 34-13*curve+6*u,34+31*curve**1.15+6*u+5*curve*(u-.5)

def paint_eyes():
    # Procedural illustration in the UV space of the eye surface.
    yy,xx=np.mgrid[:512,:1024]
    u=((xx%512)+.5)/512
    v=1-(yy+.5)/512
    curve=np.sin(pi*u)**.68
    x=(u-.465)*66*np.where(xx<512,-1,1)
    y=34-13*curve+6*u+v*(13*curve+31*curve**1.15+5*curve*(u-.5))-46
    c=np.zeros((*x.shape,3))+rgb('#fff9ef')
    def paint(mask,col):
        nonlocal c
        c=mix(c,col,np.clip(mask,0,1)[:,:,None])
    def soft(value):
        return np.clip(value*10+.5,0,1)
    def dot(cx,cy,w,h):
        return soft((1-((x-cx)/w)**2-((y-cy)/h)**2)*w)
    def flare(cx,cy,w,h):
        return np.exp(-((x-cx)/w)**2-((y-cy)/h)**2)
    def spark(cx,cy,w,h):
        return soft((1-(abs((x-cx)/w)**.62+abs((y-cy)/h)**.62))*w)
    paint(.55*v**5+.42*(2*u-1)**6,'#bc8297')
    paint(.32*soft(v-.76),'#8880ac')
    r=np.hypot(x/20,y/24.6)
    theta=np.arctan2(y/24.6,x/20)
    iris=soft((1-r)*20)
    paint(iris,'#241533')
    paint(iris*soft((.945-r)*18),'#323163')
    field=iris*soft((.875-r)*16)
    paint(field,'#234393')
    paint(field*np.clip((9-y)/18,0,1),'#08899f')
    paint(field*np.clip((-y-3)/14,0,1),'#1ddacb')
    paint(field*(.18+.28*np.sin(theta*33+np.sin(theta*8))**2)*np.exp(-((r-.66)/.15)**2),'#72fffd')
    paint(field*(.21+.25*np.sin(theta*53+np.sin(theta*8))**2)*np.exp(-((r-.82)/.07)**2),'#2c3281')
    paint(.75*flare(0,-17,12,6),'#abffd9')
    paint(.74*flare(0,-20,6,2),'#faffe2')
    paint(dot(0,1,9,15),'#303071')
    paint(dot(0,2,8,14),'#130f33')
    paint(.43*flare(0,-9,5,5),'#3858ab')
    paint(.52*iris*np.clip((y+1)/12,0,1),'#150e36')
    paint(.32*flare(-10,11,9,5),'#a779ff')
    paint(.65*dot(11,6,5,2.6),'#8998e8')
    paint(.6*flare(12,-6,6,5),'#c9ffd3')
    paint(dot(-10.6,9,5.7,4.55),'#fffefa')
    paint(dot(-4.5,4.5,1.7,1.9),'#fffdfa')
    paint(spark(10,-6.7,4.5,6.3),'#fff8c3')
    paint(dot(-9,-11,1.8,1.6),'#f6fffc')
    paint(dot(14,8,1.6,1.5),'#fffefa')
    paint(dot(-11,-10,1,1.2),WHITE)
    paint(dot(3,-16.2,.9,.8),WHITE)
    buf=io.BytesIO()
    Image.fromarray(np.uint8(np.clip(c,0,1)*255+.5)).save(buf,format='PNG')
    return buf.getvalue()

def eyes(s):
    def closed(u):
        return 34-8.4*max(0,sin(pi*u))**.85+6*u
    def dome(u,v):
        x=(20+66*u)*s
        lo,hi=eye_bounds(u)
        y=lo+v*(hi-lo)
        return on_face(x,y,1.27+4.1*sin(u*pi)*sin(v*pi))
    surface(dome,34,14,WHITE,group='Eyes',shade=0,uv=lambda u,v:((.501+.498*u) if s==1 else (.001+.498*u),1-v))
    # A shaped upper and lower lid close over the iris. The texture stays still.
    for top in [True,False]:
        def lid(u,v,blink):
            x=(20+66*u)*s
            lo,hi=eye_bounds(u)
            edge=hi if top else lo
            y=edge+v*(closed(u)-edge)*(1 if blink else 0)
            t=(y-lo)/max(1.e-5,hi-lo)
            z=2.08+4.8*sin(u*pi)*sin(t*pi)
            return on_face(x,y,z)
        def tone(u,v):
            x=20+66*u
            edge=eye_bounds(u)[int(top)]
            base=skin_tone(x,edge)
            return mix(base,'#eda19a',.43*v*sin(pi*u))*(.975-.055*max(0,s*(u-.31)))
        surface(lambda u,v:lid(u,v,False),34,8,tone,group='Lashes',shade=0,
                morph=lambda u,v:lid(u,v,True))
    # Upper and lower eyeliner, with a separate target for the closed eyelids.
    def border(u,v,blink=False,top=True):
        x=(20+66*u)*s
        y=closed(u) if blink else eye_bounds(u)[int(top)]
        t=max(0,sin(pi*u))**.53
        thick=(.1+5.9*t*(.46+u)+1.8*u) if top else (.09+1.55*t*(.25+u))
        if blink:thick*=.79 if top else .5
        y+=thick*(v-.25 if top else v-.68)
        return on_face(x,y,3.1+(3.8 if blink else 0)*sin(pi*u))
    for top in [True,False]:
        surface(lambda u,v:border(u,v,False,top),38,2,
            lambda u,v:mix('#9c4455','#26152d',clamp((u+.09)*3.5) if top else .76*u),
            group='Lashes',shade=0,morph=lambda u,v:border(u,v,True,top))
    def lash(x0,dest,w):
        def shape(u,v,blink=False):
            center=border(x0,.22,blink)*1000-[0,1500,0]
            x,y,z=center
            x=abs(x)
            return on_face(s*(x+(dest[0]-x)*u),y+((dest[1]-16 if blink else dest[1])-y)*u**1.28+(v-.4)*w*(1-u),3.28+(2.8*(1-u) if blink else 0))
        surface(shape,6,2,'#25142b',group='Lashes',shade=0,morph=lambda u,v:shape(u,v,True))
    lash(.88,(96,56),8)
    lash(.953,(92,45),6)
    lash(.79,(84,64),4.5)
    # Brow and eyelid folds.
    def stroke(coords,widths,color,offset=1.6,steps=4):
        def ribbon(u,v):
            x,y=spline(coords,u)
            return on_face(x*s,y+(v-.5)*spline(widths,u),offset)
        surface(ribbon,steps*(len(coords)-1),2,color,group='Head',shade=0)
    stroke([(21,80),(31,84),(51,89.5),(68,90),(83,84)],[.3,4.9,5.2,3.7,.1],'#644364')
    stroke([(27,67),(44,74),(61,75),(77,69)],[.1,1.5,1.25,.1],'#bb6867')
    stroke([(37,17),(54,16),(67,18)],[0,1.4,0],'#f08a82')
    for i in range(3):
        stroke([(54+6*i,6+i),(58+6*i,13+i)],[1.25,.2],'#f69088')
    if s==1:
        ell(on_face(78,15,1.1),(.0015,.0015,.0015),'#763e55',n=8,m=5,group='Head',shade=0)
    # Small wing at the lower lid.
    for i in (0,1):
        stroke([(79+i*3,33+i*2),(83+i*4,29+i*2)],[1.9,0],'#572945')
def mouth():
    def lip(u,v):
        x=2*u-1
        y=-20+3.8*x*x-.7*g(x,.35)
        return on_face(20*x,y+(v-.5)*(1-x*x)*2.3,1.1)
    def lower(u,v):
        x=2*u-1
        return on_face(15*x,-21.3+2.2*x*x-4*(1-v)*(1-x*x),.79)
    surface(lower,21,3,lambda u,v:mix('#ffbba8','#ee7781',v),group='Head',shade=0)
    surface(lip,24,2,'#8b3440',group='Head',shade=0)
    def glint(u,v):
        return on_face(10*u-7,-23.7+(.5-v)*1.45*sin(u*pi),1.4)
    surface(glint,10,1,'#fff0d1',group='Head',shade=0)
    for s in [-1,1]:
        ell(on_face(s*18.7,-16.8,.9),(.00125,.00105,.0011),'#993e49',n=8,m=4,group='Head',shade=0)
    # Nose highlight and small painted shadow.
    surface(lambda u,v:on_face(6.4*u-5.8,6.25+2.4*v*sin(pi*u),.66),8,1,'#fff6e8',group='Head',shade=0)
    surface(lambda u,v:on_face(5*u-.5,1-1.6*sin(u*pi)*(1-v),.42),8,1,'#d57570',group='Head',shade=0)

def build():
    head()
    eyes(-1)
    eyes(1)
    mouth()
    return paint_eyes()
