"""Layered, tapered tresses and jewellery. Control points in millimetres."""
from atelier import *
from face import point,clamp,g
from functools import lru_cache

NIGHT='#41326f'
SHADOW='#7665ad'
PERIWINKLE='#a7a1ef'
LILAC='#cecaff'
SILVER='#f2efff'
ICE='#a0f4ff'
CYAN='#3dc4d7'
DEEP='#205685'

def cap():
    # Embossed foundation follows a higher hairline at the forehead.
    def at(u,v):
        a=tau*u
        b=1.5707*v+(1-v)*(-.87+1.18*clamp((cos(a)+.06)/.74)**1.5)
        flow=.0017*cos(24*a-.7*b)*cos(b)
        return ((.136+flow)*sin(a)*cos(b),1.568+.157*sin(b),-.015+(.149+flow)*cos(a)*cos(b))
    def col(u,v):
        return mix(SHADOW,LILAC,.86*v+.08*cos(24*tau*u-1.5*v))
    surface(at,72,19,col,True,group='Head',shade=.77)

def lock(path,group='Head',twist=0,tone=0,streak=True,steps=4,n=12,offset=0,outline=False):
    # A rounded lens, twisting with the guide curve. Taper and tilt can be
    # specified at every key. Local normals point outwards from the head.
    path=np.array(path,float)
    count=(len(path)-1)*steps
    @lru_cache(None)
    def frame(v):
        line=spline(path,v)
        mid=point(*line[:3])
        t=norm((spline(path,v+.001)-spline(path,v-.001))[:3])
        tilt=radians(line[5] if len(line)>5 else twist)
        w=np.array([cos(tilt),0.,-sin(tilt)])
        outward=norm(np.cross(t,w))
        across=norm(np.cross(outward,t))
        return mid,across,outward,.001*max(.05,line[3]),.001*max(.05,line[4])
    def at(u,v):
        mid,w,d,width,depth=frame(v)
        a=tau*u
        return mid+w*(sin(a)*width)+d*(depth*cos(a)*(1-.22*sin(a)**2))
    def paint(u,v):
        mid,w,d,width,depth=frame(v)
        side=sin(tau*u)
        front=cos(tau*u)
        y=mid[1]
        glow=g(y-1.654-.009*side+.004*sin(mid[0]*75),.014)
        edge=(1-abs(front))**1.45
        strand=.5+.5*sin(17*side+v*3+offset)
        base=mix(PERIWINKLE,LILAC,clamp(.5+3.4*(y-1.57)+.13*front-.21*side))
        if tone==1:base=mix(base,SHADOW,.41)
        if tone==2:base=mix(base,SHADOW,.27)
        if tone==3:base=mix(base,ICE,.8)
        if tone==4:base=mix(base,NIGHT,.59)
        base=mix(base,SILVER,(.105+.66*glow+.12*strand)*max(0,front))
        base=mix(base,NIGHT,clamp(.58*edge+.51*max(0,-front)+.25*g(side-.55,.18)))
        fade=clamp((1.46-y)*2.5)
        if tone==2 or tone==3:fade=clamp((1.564-y)*3.5)
        if tone==4:fade=clamp((1.29-y)*2.6)
        if tone==3:fade=1
        c=mix(CYAN,ICE,clamp(.44*front-.16*side+.55*g(y-1.25,.079)+.20*v))
        c=mix(c,DEEP,clamp(.46*edge+.31*max(0,-front)+.34*g(side-.58,.22)))
        if tone==4:c=mix(c,DEEP,.58)
        return mix(base,c,fade)
    surface(lambda u,v:at(-u,v),n,count,lambda u,v:paint(-u,v),True,group=group,shade=.69)
    # Hand-drawn ribbons of reflected light follow the lens surface.
    def line(s,e,a,width,col,div=12,wave=.011):
        def pos(u,v):
            t=s+(e-s)*v
            l=a+width*(u-.5)*sin(pi*v)**.6+wave*sin(v*pi)
            p=at(l,t)
            return p+frame(t)[2]*(.00057+frame(t)[4]*.065)
        surface(pos,1,div,col,group=group,shade=.04)
    if streak:
        line(.095,.89,-.072,.007,'#f7faff' if tone in (0,3) else '#bbd2ff',count)
        line(.22,.995,.129,.009,'#6d5cab' if tone in (0,1) else '#4088b5',count)
        if tone==0:
            t=min(range(count+1),key=lambda i:abs(frame(i/count)[0][1]-1.653))/count
            if .09<t<.89:
                k=frame(t)[0][0]*103
                t+=sin(k)*.019
                size=.018+.012*cos(k)+.005
                line(t-size,t+size*.95,-.024,.066,mix(SILVER,WHITE,.75),6)
                if sin(k)>-.35:
                    line(t-.012,t+.016,.037,.018,WHITE,5)
    if outline:
        line(.013,.993,-.215,.014,'#604e91',count,wave=.001)
        line(.201,.998,.214,.016,'#604e91',count,wave=-.002)

def fringe():
    # Asymmetrical centre part, swept across the brow.
    lock([(-9,220,-36,10,5),(-58,212,12,34,12),(-98,181,50,43,17),(-121,130,54,36,18),
        (-128,67,55,23,15),(-134,14,57,11,8),(-148,-22,50,.2,.2)],twist=-54,tone=1,outline=True)
    lock([(11,216,-36,12,6),(65,207,7,38,14),(107,174,45,38,15),(129,109,53,30,17),
        (133,53,56,17,14),(148,4,50,.2,.2)],twist=54,tone=1,outline=True)
    lock([(7,219,-9,10,4),(-40,213,46,34,11),(-87,184,83,40,16),(-102,133,95,30,14),
        (-103,88,98,16,9),(-118,47,96,.1,.1)],twist=-39,outline=True)
    lock([(14,221,-14,9,3),(54,212,31,39,11),(90,179,80,42,15),(105,124,94,25,12),
        (106,81,89,14,8),(118,41,90,.1,.2)],twist=40,outline=True)
    lock([(-10,222,0,14,6),(-50,206,64,32,12),(-76,177,104,32,14),(-86,129,117,24,11),
        (-83,96,119,15,7),(-89,61,117,.2,.3)],twist=-29,tone=1,outline=True)
    lock([(6,218,-25,12,6),(35,225,31,24,9),(62,201,76,31,15),(73,165,106,30,14),
        (76,125,122,22,12),(87,90,118,12,7),(105,75,105,.1,.1)],twist=26,outline=True)
    lock([(-18,218,12,9,4),(-38,205,76,32,13),(-47,168,122,32,14),(-54,129,136,26,10),
        (-64,100,132,14,7),(-76,81,126,.1,.2)],twist=-18,outline=True)
    lock([(12,219,8,9,3),(18,211,65,27,11),(27,178,113,31,14),(32,141,134,24,13),
        (43,109,137,15,10),(61,84,130,.2,.3)],twist=15,tone=1,outline=True)
    lock([(6,228,0,2,2),(19,220,59,24,10),(34,190,108,28,12),(49,153,136,23,11),
        (60,118,136,14,7),(76,104,130,.2,.3)],twist=17,outline=True)
    lock([(-4,218,-16,12,7),(-7,220,61,31,12),(-15,184,118,36,17),(-25,145,143,29,12),
        (-33,106,145,18,8),(-49,76,136,.2,.1)],twist=-7,outline=True)
    lock([(-4,226,3,10,4),(1,211,81,18,11),(6,181,122,23,15),(6,136,152,19,11),
        (-2,96,153,14,8),(-3,70,143,7,4),(5,49,133,.1,.2)],twist=1,outline=True)
    # Isolated tapered wisps crossing the principal masses.
    lock([(-52,184,90,1,1),(-67,152,131,5,4),(-71,114,139,4,3),(-63,74,131,.1,.1)],
        twist=-20,n=8,streak=False)
    lock([(40,183,114,1,1),(23,137,152,6,4),(22,100,155,5,3),(34,74,136,.2,.1)],
        twist=10,n=8,streak=False)
    lock([(-2,222,-23,3,2),(-25,240,-23,6,4),(-52,245,-27,5,3),(-81,233,-31,3,2),(-91,216,-33,.1,.1)],
        twist=-15,n=8,streak=False)
    lock([(1,219,-2,3,2),(17,240,-4,5,3),(37,246,-6,3,2),(57,244,-8,.2,.1)],twist=15,n=8,streak=False)

def side_locks(s):
    tag='Locks'+('R' if s==1 else 'L')
    def strand(path,**args):
        lock([[s*x,y,z,w,d,s*a] for x,y,z,w,d,a in path],tag,**args)
    shift=(s-1)*15
    strand([(95,156,78,20,10,30),(114,92,94,24,14,34),(115,27,99,20,14,31),
        (114,-38,109,19,11,12),(131,-92,120,19,12,11),(148,-149,133,17,9,6),
        (144,-210+shift,156,12,7,-14),(122,-254+shift,181,4,4,-23),(109,-259+shift,189,.15,.1,-12)],tone=2,outline=True)
    strand([(89,143,92,14,8,39),(103,98,112,20,12,30),(109,27,117,14,10,22),
        (103,-23,122,14,10,13),(113,-69,127,12,8,9),(121,-113,140,9,7,3),
        (112,-149,154,5,4,-6),(108,-168,165,.2,.15,0)],outline=True)
    strand([(82,132,108,6,4,26),(95,86,124,7,5,26),(101,24,130,6,4,17),
        (92,-25,131,4,3,9),(102,-69,139,.1,.1,2)],tone=0,n=8,streak=False)
    strand([(119,95,101,3,2,40),(134,28,88,6,4,40),(131,-36,91,5,4,20),
        (148,-93,101,6,4,10),(162,-158,119,4,3,0),(154,-203,159,.1,.1,0)],tone=3,n=8,streak=False)
    # Temple to shoulder, outside the ear.
    strand([(36,216,-24,12,8,50),(97,187,-1,37,14,64),(135,137,9,38,17,72),
        (147,74,4,35,19,75),(152,22,-12,31,16,76),(157,-33,-35,25,14,66),
        (165,-78,-74,16,10,47),(183,-103,-109,.1,.1,38)],tone=1,outline=True)

def mane():
    # Cascading back locks have different lengths, curls and rhythms.
    for k in range(-4,5):
        q=k/4
        a=pi*q*.48
        s=sin(a)
        c=cos(a)
        x=142*s
        z=-48-116*c
        ang=180-degrees(a)
        trend=sin(2*k)*29
        p=[(s*11,218,-17-c*10,15,6,ang),
           (s*87,201,-30-85*c,38,16,ang),
           (x*.92,145,-36-119*c,39,21,ang),
           (x*1.035,65,z,42,24,ang),
           (x*1.095,-38,z-17,44,24,ang),
           (x*1.17+19,-146,z-63,49,24,ang-12),
           (x*1.28+26,-230+trend,z-81,55,22,ang-15+22*q),
           (x*1.41-4,-369+trend,z-71,54,24,ang+10+30*q),
           (x*1.57-36,-481+79*abs(q)+trend,z-106,45,19,ang+15+48*q),
           (x*1.68-31,-564+77*abs(q)+trend,z-115,22,12,ang+56*q),
           (x*1.55+trend,-617+80*abs(q)+trend,z-101,.1,.1,ang+66*q)]
        lock(p,'Hair',tone=1 if k%2 else 0,n=12,steps=3,offset=k,outline=k%2==0)
    for s in [-1,1]:
        def outer(path,**args):
            lock([[s*x,y,z,w,d,s*a] for x,y,z,w,d,a in path],'Hair',steps=3,**args)
        outer([(114,109,-39,25,20,55),(123,0,-55,37,22,51),(130,-111,-114,42,26,22),
            (151,-226,-164,52,26,21),(170,-344,-156,55,25,25),(182,-450,-158,39,18,31),
            (202,-539,-189,24,12,28),(238,-579,-219,.1,.1,20)],tone=4)
        outer([(122,127,-40,21,15,103),(150,54,-63,37,21,104),(170,-59,-90,34,20,99),
            (189,-127,-121,37,18,79),(223,-202,-145,33,17,48),(253,-282,-150,32,17,6),
            (261,-375,-159,24,14,-17),(245,-433,-158,15,9,-31),(204,-463,-146,.15,.1,-40)],tone=2,outline=True)
        outer([(105,157,-68,4,2,85),(156,57,-78,13,6,86),(189,-74,-96,15,8,54),
            (251,-190,-128,15,8,15),(270,-279,-146,9,6,0),(247,-337,-142,.1,.1,-30)],tone=0,n=8,streak=False)
        outer([(95,175,-107,4,3,126),(142,76,-109,22,13,132),(156,-62,-158,24,16,139),
            (201,-171,-212,25,16,155),(220,-274,-226,27,13,157),(188,-398,-247,19,11,166),
            (185,-474,-263,11,7,167),(217,-509,-258,.2,.1,176)],tone=2)
        outer([(143,53,-86,3,2,138),(162,-57,-113,6,4,124),(197,-173,-180,6,4,124),
            (243,-274,-200,6,4,133),(267,-413,-187,4,3,135),(247,-480,-189,.2,.2,162)],tone=3,n=8,streak=False)

def build():
    cap()
    mane()
    for s in [-1,1]:
        side_locks(s)
    fringe()
    ornaments()

def ornaments():
    # Tilted crescent with a beveled gold edge, over a pleated silk cockade.
    origin=point(128,129,97)
    axis=rotY(.64)@rotZ(-.24)
    def p(x,y,z=0):
        return origin+axis@np.array([x,y,z])*.001
    def edge(u,v):
        a=tau*u
        r=(1+.1*cos(a*12))*(16+25*v)
        return p(r*sin(a),r*cos(a),-11+3*v+3.8*cos(12*a))
    surface(edge,72,3,lambda u,v:mix(NAVY,INDIGO,.56+.4*cos(12*tau*u)),True,group='Head',shade=.62)
    tube([edge(i/96,1) for i in range(96)],.0014,GOLD,closed=True,group='Head',shine=.6)
    ell(p(0,0,-6),(.035,.035,.012),INK,n=32,m=12,rot=axis,group='Head')
    tube([p(32*cos(a),32*sin(a),0) for a in np.arange(52)*tau/52],.0015,TEAL,closed=True,group='Head',shine=.57)
    def curve(u,v):
        a=pi*(.29+1.42*u)
        outer=30*np.array([cos(a),sin(a)])
        b=pi*(.425+1.15*u)
        inside=np.array([12.73+23.66*cos(b),24.49*sin(b)])
        x,y=outer*(1-v)+inside*v
        return p(x,y,8+5*sin(pi*v)*sin(pi*u))
    surface(curve,40,6,lambda u,v:mix('#e98839',LIGHTGOLD,.55+.44*cos(v*pi*2-2)),group='Head',shine=.4,shade=.35)
    for v in [0,1]:
        tube([curve(i/40,v) for i in range(41)],.00085,'#fff3b6',group='Head',shine=.34)
    def jewel(x,y,r,z):
        vs=[p(x,y,z+r*.55),p(x,y,z-1)]
        for i in range(8):
            a=i*pi/4
            rad=r*(.39 if i%2 else 1)
            vs.append(p(x+rad*sin(a),y+rad*cos(a),z))
        for j in range(8):
            a=j+2
            b=2+(j+1)%8
            mesh([vs[0],vs[b],vs[a]],[(0,1,2)],[MINT,'#138494',TEAL,'#0f829e','#1ce8d3',MINT,WHITE,TEAL][j],group='Head',shade=.16)
        tube(vs[2:],.0016,LIGHTGOLD,closed=True,group='Head',shine=.43)
    jewel(9,1,16,11)
    # Fan of tapered, engraved feathers.
    for i,(x,y) in enumerate([(7,69),(34,73),(54,44)]):
        def feather(u,v):
            width=[9,12,8][i]*sin(pi*v)**.76*(u*2-1)
            return p(x*(.46+.54*v)+width+5*sin(pi*v),y*(.36+.64*v)-width*.48,-12+4*sin(u*pi))
        surface(feather,4,10,lambda u,v:mix('#087591',MINT,.25+.65*v-.23*abs(u-.5)),group='Head',shade=.48)
        for k in (0,.5,1):
            tube([feather(k,j/10) for j in range(11)],.00095,LIGHTGOLD if k!=.5 else GOLD,sides=4,group='Head')
    # Hanging chains attached to the outside edge of the pin.
    for i in [0,1]:
        trail=[p(9,-28,-4),p(20,-46-8*i,-8),p(40,-55-11*i,-14),p(58,-38-8*i,-25),p(54,-11,-33)]
        tube(trail,.0011,GOLD,sides=5,steps=6,group='Head',shine=.35)
        for v in [.14,.28,.43,.56,.7,.84]:
            ell(spline(trail,v),(.00245,)*3,IVORY if i else GOLD,n=8,m=5,group='Head',shine=.5)
    # Small paired hairclips on the other temple.
    for i in [0,1]:
        path=[point(-x,y-14*i,z+4*i) for x,y,z in [(80,110,134),(95,117,126),(111,128,111),(126,138,90)]]
        tube(path,.0031,INK,steps=3,group='Head')
        tube([a+[0,0,.0021] for a in path],.0023,GOLD,steps=3,group='Head',shine=.56)
        star(path[0]+[0,0,.004],.009 if i else .012, GOLD,depth=.002,group='Head',shine=.55)
    star(point(-110,120,121),.021,LIGHTGOLD,depth=.004,group='Head',shine=.37)
    star(point(-110,120,126),.014,'#18e4d3',depth=.005,group='Head',shine=.44)
    for s in [-1,1]:
        tag='Earring'+('R' if s==1 else 'L')
        ell(point(119*s,-4,17),(.008,.008,.007),GOLD,n=12,m=8,group='Head',shine=.6)
        tube([point(s*x,y,z) for x,y,z in [(119,-5,18),(122,-15,25),(126,-42,33),(132,-62,37)]],.00135,LIGHTGOLD,steps=4,group=tag)
        for y in [-20,-32,-46]:
            ell(point((122-(y+16)*.17)*s,y,26-(y+16)*.28),(.0032,)*3,IVORY,n=8,m=5,group=tag)
        star(point(132*s,-69,37),.016,GOLD,ratio=.43,depth=.004,group=tag,shine=.6)
        star(point(132*s,-69,41),.010,MINT,ratio=.37,depth=.003,group=tag,shine=.45)
        ell(point(132*s,-89,37),(.005,.010,.005),TEAL,n=8,m=6,group=tag,shine=.57)
