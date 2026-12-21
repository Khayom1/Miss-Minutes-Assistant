"""Silk sleeves, hands, hosiery and heeled boots. The same local garment
patterns are draped along two different poses. Model units are metres.
"""
from atelier import *
from functools import lru_cache

TAU = 2 * pi
SILK = '#fffaf0'
TUCK = '#c4acd2'
LEATHER = '#242047'


def unit(v):
    return v / max(np.linalg.norm(v), 1e-9)


def gradient(stops, v):
    for (a, c), (b, d) in zip(stops, stops[1:]):
        if v <= b:
            return mix(c, d, min(1., max(0., (v-a)/(b-a))))
    return rgb(stops[-1][1])


class Pattern:
    """Cross sections along an arm, leg or finger, from top to bottom.

    Each row has (x, y, z, width radius, depth radius, gather amplitude).
    x is measured towards the outside of the body on either side.
    """
    def __init__(self, sign, group, rows, ref=(0., 0., 1.), folds=0, axis=None):
        self.side = sign
        self.group = group
        self.rows = np.asarray(rows, dtype=float)
        self.end = len(rows)-1
        self.reflect = np.array([sign, 1., 1.])
        self.ref = np.array(ref)
        self.folds = folds
        self.axis = axis

    @lru_cache(None)
    def frame(self, t):
        def sample(dt):
            return spline(self.rows, np.clip((t+dt)/self.end, 0, 1))
        q = sample(0)
        tangent = unit((sample(.01)-sample(-.01))[:3]) if self.axis is None else self.axis
        outward = unit(np.cross(self.ref, tangent))
        front = unit(np.cross(tangent, outward))
        return q, outward, front

    def point(self, t, a, extra=0.):
        q, x, z = self.frame(float(t))
        f = q[5]*cos(self.folds*a + .23*t) if self.folds else 0.
        return self.reflect*(q[:3]+x*((q[3]+extra+f)*sin(a))+z*((q[4]+extra+f)*cos(a)))

    def drape(self, n, steps, color, **kw):
        surface(lambda u,v: self.point(self.end*v, -self.side*TAU*u),
                n, self.end*steps, color, wrap=True, group=self.group, **kw)

    def strip(self, t, b, extra, color, n=20, **kw):
        surface(lambda u,v: self.point(t+(b-t)*v, -self.side*TAU*u, extra),
                n, 1, color, wrap=True, group=self.group, **kw)

    def edge(self, t, radius=.0016, extra=.0008, color=GOLD, n=24):
        tube([self.point(t, a*TAU/n, extra) for a in range(n)],
             radius, color, 5, closed=True, group=self.group, shine=.45)

    def cord(self, coords, radius, color, extra=.0015, **kw):
        tube([self.point(t,a,extra) for t,a in coords], radius, color,
             sides=5, group=self.group, **kw)


def hand(s, group, wrist, axis):
    # A small amount of forearm pronation leaves the thumb at the front.
    thumb = np.array([-.59, 0., .81]) if s>0 else np.array([-.77, 0., .64])
    back = unit(np.cross(thumb, axis))
    width = unit(np.cross(axis, back))

    def local(length, thick, spread):
        return wrist + axis*length + back*thick + width*spread

    palm = Pattern(s, group, [
        (*local(-.014, 0, 0), .0175, .0225),
        (*local(.004, 0, 0), .016, .022),
        (*local(.021, -.0005, .002), .016, .027),
        (*local(.039, -.001, .002), .016, .032),
        (*local(.057, -.001, 0), .014, .034),
        (*local(.068, -.001, -.001), .011, .033),
        (*local(.074, -.001, .0005), .009, .028),
        (*local(.076, -.001, .003), .001, .020),
        (*local(.076, -.001, .003), 0., 0.),
    ], width, axis=axis)
    palm.drape(18, 2, lambda u,v: gradient([
        (0, '#dc8076'), (.26, SKIN), (.58, '#ffd3bb'), (.91, '#f6a593'), (1, SKIN)
    ], v), label='Palm')

    # Each digit follows its own knuckles and distal joint. Flexion increases
    # from the relaxed index through the little finger.
    for i, (offset, length, r, curl, fan) in enumerate([
        (.024, .070, .00845, .018, .013),
        (.0071, .078, .00855, .028, .002),
        (-.010, .073, .00782, .033, -.003),
        (-.025, .060, .00660, .031, -.013),
        (.013, .071, .0112, .032, .029)
    ]):
        if i == 4:
            def finger(f):
                return local(.019+length*f, -.002-curl*(.19*f+.81*f*f),
                             offset+fan*sin(1.8*f))
            radii = (.32, 1.38, 1.15, .96, .82, .80, .77, .68, .41, .0)
        else:
            def finger(f):
                return local((.054 if i==3 else .059) + (length+.005)*f,
                             .0015+.002*sin(pi*f)-curl*(.03*f+.97*f*f),
                             offset*(.91+.09*min(1,f*7))+fan*(f**1.12))
            radii = (.38, 1.08, .945, .90, .85, .88, .8, .72, .45, .0)
        finger_rows = [
            (*finger(f), r*m, r*m*1.035)
            for f,m in zip((0, .14, .32, .445, .56, .68, .79, .92, .978, 1), radii)
        ]
        digit = Pattern(s, group, finger_rows, width)
        def tint(u,v):
            return gradient([(0, SKIN), (.14, '#ffc5ae'), (.34, '#f8b19e'),
                             (.51, SKIN), (.68, '#f7ad96'), (.78, SKIN),
                             (1, '#f09588')], v)
        digit.drape(10, 1, tint, label='Finger')
        # Almond-shaped shell of opalescent lacquer, curved along the distal joint.
        def nail(u,v):
            a = pi*.5 - s*(u-.5)*1.38*sqrt(max(0.,sin(pi*v)))
            return digit.point(5.85+2.02*v, a, .00065)
        surface(nail, 5, 6, lambda u,v: gradient([
            (0, '#e38182'), (.38, '#f6999d'), (.82, '#ffd1c0'), (1., IVORY)
        ], v), group=group, shine=.7)
        if (i==1 and s<0) or (i==2 and s>0):
            digit.strip(1.58, 1.98, .0008, GOLD, n=12, shine=.8)
            ell(digit.point(1.76, pi*.5, .001), (.0031,.0037,.003),
                MINT, 8, 4, group=group, shine=.65)


def sleeves(s):
    group = 'ArmR' if s>0 else 'ArmL'
    # Rounded puff at the shoulder, gathered above a narrow ribbon.
    shoulder = Pattern(s, group, [
        (.170,1.375,0,.001,.001,0),
        (.178,1.366,0,.033,.034,.001),
        (.184,1.354,0,.051,.053,.0025),
        (.191,1.336,0,.066,.065,.0028),
        (.198,1.309,0,.074,.074,.004),
        (.205,1.281,0,.072,.072,.0049),
        (.212,1.255,0,.059,.060,.0032),
        (.218,1.242,0,.042,.044,.001),
        (.221,1.229,0,.041,.042,0),
        (.223,1.22,0,.043,.046,0),
    ], folds=8, axis=unit(np.array([.274,-1,0])))
    def porcelain(u,v):
        return gradient([(0, TUCK), (.20, IVORY), (.42, SILK), (.62, IVORY),
                         (.76, '#ecd9dd'), (.88, TUCK), (1, INDIGO)], v)
    shoulder.drape(32, 2, porcelain, shine=.08, label='Puffed cap sleeve')
    # Embroidered double arc running around the upper arm.
    ribbon = Pattern(s, group, [
        (.216,1.248,0,.044,.046),
        (.217,1.244,0,.054,.056),
        (.219,1.236,0,.051,.053),
        (.222,1.223,0,.049,.051),
        (.224,1.216,0,.049,.051),
        (.225,1.212,0,.043,.045),
    ], axis=unit(np.array([.274,-1,0])))
    ribbon.drape(24,1,lambda u,v: mix(NAVY, INDIGO, sin(pi*v)),shine=.18)
    ribbon.edge(1, .002, color=LIGHTGOLD)
    ribbon.edge(4, .002)
    ribbon.strip(2.18,2.77,.0009,TEAL,24,shine=.2)
    for a in np.linspace(-.27, -.27+TAU, 10, endpoint=False):
        enamel(lambda x,y,h: ribbon.point(2.45-.84*y,a+.173*x*s,h+.001),GOLD,group)

    if s>0:
        elbow = np.array([.265,1.067,-.024])
        wrist = np.array([.335,.824,.036])
    else:
        elbow = np.array([.263,1.065,.022])
        wrist = np.array([.275,.875,.164])
    axis = unit(wrist - elbow)
    def below(t):
        return wrist - t*axis
    def row(t,r,f=0.,ratio=1.04):
        return (*below(t),r,r*ratio,f)

    # Compressed folds near the elbow and a more pronounced gather at the wrist.
    bishop = Pattern(s,group,[
        (.220,1.237,0,.04,.044,0),
        (.225,1.217,0,.044,.047,.0012),
        (.227,1.199,0,.047,.05,.003),
        (.235,1.166,elbow[2]*.3,.049,.051,.0027),
        (.245,1.131,elbow[2]*.55,.05,.052,.0024),
        (.253,1.101,elbow[2]*.82,.05,.051,.002),
        (.259,1.084,elbow[2]*.92,.052,.053,.0036),
        (*elbow,.048,.05,.0026),
        (*elbow+axis*.018,.054,.056,.0038),
        (*elbow+axis*.05,.058,.061,.003),
        row(.144,.064,.0038),
        row(.114,.065,.0043),
        row(.092,.059,.0048),
        row(.079,.049,.0054),
        row(.071,.034,.0027),
        row(.061,.027,0),
    ],folds=8)
    def silk(u,v):
        return gradient([(0,TUCK), (.18, IVORY), (.39, SILK), (.446, IVORY),
                         (.47, '#e2d0de'), (.54, IVORY), (.72, SILK),
                         (.82, IVORY), (.93, TUCK), (1.,INDIGO)],v)
    bishop.drape(32,2,silk, shine=.075, label='Gathered silk')
    cuff = Pattern(s,group,[
        row(.078,.033),row(.072,.036),row(.067,.034),row(.051,.03),
        row(.026,.025,ratio=1.16),row(.015,.024,ratio=1.16),
        row(.009,.027,ratio=1.16),row(.006,.022,ratio=1.15)
    ])
    cuff.drape(20,1,lambda u,v: gradient([(0,INK),(.27,NAVY),
                                        (.63,INDIGO),(1,INK)],v),shine=.3)
    cuff.edge(1.25,.0024, color=GOLD)
    cuff.edge(6,.0018, color=LIGHTGOLD)
    cuff.strip(5.,5.55,.001,TEAL,shine=.18)
    # Tapered teal inset beneath the crossing gold braid.
    surface(lambda u,v: cuff.point(2+3*v,.54-s*(u-.5)*1.02,.001),
            6,3,lambda u,v: mix('#086a84',TEAL, .6*sin(pi*u)),
            group=group, shine=.25)
    for k in (-1,1):
        cuff.cord([(t,.54+k*.5) for t in (1.55,2,3,4,5)],.0013,GOLD,.002)
        for t in (2.1,3,3.85):
            cuff.cord([(t+j*.21,.54+k*(.49-j*.245)) for j in range(5)],
                      .0012,LIGHTGOLD,.0023,shine=.4)
    # Narrow fluted edging beneath the gauntlet.
    frill = Pattern(s,group,[
        row(.014,.021,0,1.16), row(.006,.026,.001,1.18),
        row(-.001,.029,.0032,1.15),row(-.009,.031,.004,1.15),
    ],folds=9)
    frill.drape(36,1,lambda u,v: mix(TUCK,SILK,v**.7))
    frill.strip(2.52,3,.00045,GOLD,36)
    hand(s, group, wrist, unit(axis+np.array([-.09, -.34 if s<0 else 0, -.045])))


def enamel(at, color=GOLD, group='Base', ratio=.33):
    """Raised four-pointed inlay steeped to the local cloth surface."""
    points = [at(0,0,.0028)]
    for i in range(8):
        r = ratio if i%2 else 1.
        points.append(at(r*sin(i*pi/4), r*cos(i*pi/4), .0014))
    mesh(points, [(0,(i+1)%8+1,i+1) for i in range(8)], color,
         group=group, shine=.52, shade=.75)


def leg(s):
    # Left knee slightly bent with the foot placed behind the supporting leg.
    if s>0:
        knee = np.array([.069,.497,.061])
        ankle = np.array([.086,.137,.061])
        yaw = -.065
    else:
        knee = np.array([.093,.511,-.024])
        ankle = np.array([.138,.137,-.105])
        yaw = .23
    kx, ky, kz = knee
    def calf(y,r,d,back):
        x, _, z = ankle+(knee-ankle)*((y-ankle[1])/(ky-ankle[1]))
        return (x,y,z-back,r,d)
    # The sweep includes the kneecap, hollow behind the knee, and twin
    # changes of curvature of the calf and Achilles.
    stocking = Pattern(s,'Base',[
        (.086,.917,0,.082,.091),
        (.086,.87,.004 if s>0 else -.003,.081,.097),
        (.086,.805,.014 if s>0 else -.007,.077,.093),
        (.086,.76,.02 if s>0 else -.01,.074,.088),
        (.086,.706,.025 if s>0 else -.015,.071,.083),
        (.085,.665,.03 if s>0 else -.019,.067,.079),
        (.081,.61,.038 if s>0 else -.023,.060,.069),
        ((kx+.082)*.5,ky+.056,kz-.012,.052,.059),
        (kx,ky+.024,kz-.004,.047,.053),
        (kx,ky+.005,kz,.045,.052),
        (kx,ky-.015,kz-.003,.044,.05),
        calf(ky-.042,.043,.046,.008),
        calf(.425,.045,.051,.014),
        calf(.39,.049,.058,.023),
        calf(.356,.05,.059,.029),
        calf(.31,.044,.052,.032),
        calf(.263,.036,.045,.029),
        calf(.214,.028,.035,.022),
        calf(.17,.024,.029,.013),
        calf(.127,.023,.026,.003)
    ], axis=np.array([0,-1,0]))
    def dye(u,v):
        # Graduated twilight dye and a slender woven sheen.
        c = gradient([(0,INK),(.16,'#262044'),(.25,'#4b426c'),(.39,'#574c77'),
                      (.48,'#605379'),(.575,'#3c345f'),(.69,'#504974'),
                      (.82,'#4a426e'),(.9,'#272646'),(1,INK)],v)
        sheen = max(0, cos(TAU*u+.25))**26
        return mix(c, '#ab9ac3', sheen*.17*sin(pi*v))
    stocking.drape(24, 2, dye, shine=.125, label='Twilight hosiery')
    stocking.strip(3.88,4.6,.0013,NAVY,24)
    stocking.edge(3.9,.0016,.0014,GOLD)
    stocking.edge(4.6,.0012,.0016,LIGHTGOLD)
    # Stylised embroidered garter, worn over opaque stockings.
    for i in range(10):
        ang = .25 + i*TAU/10
        enamel(lambda x,y,h: stocking.point(4.25-.30*y, ang+.143*s*x, .002+h),
               TEAL if i%2 else GOLD,ratio=.58)
    at = lambda x,y,h: stocking.point(4.92-.5*y,.25+.185*s*x,h+.0018)
    enamel(at,LIGHTGOLD)
    ell(at(0,0,.004),(.005,.006,.0038),TEAL,8,4,group='Base',shine=.6)
    boots(s, ankle, yaw)


def ease(x):
    a = min(1.,max(0.,x))
    return a*a*(3-2*a)


def boots(s, ankle, yaw):
    # A single continuous instep, following the toe spring and the heel lift.
    transform = np.diag([s,1,1])@rotY(yaw)
    origin = np.array([s*ankle[0],0.,ankle[2]])
    def world(x,y,z):
        return origin + transform@[x,y,z]
    def arch(z):
        return .045*ease((.083-z)/.106) + .010*ease((z-.123)/.048)
    def signed(x,p):
        return copysign(abs(x)**p,x)
    rows = np.array([
        # width, toe, heel, base height, arch strength, ankle tilt
        (.045,.166,-.063,0.,1.,0.),
        (.046,.168,-.064,.004,1.,0.),
        (.046,.168,-.064,.016,1.,0.),
        (.045,.166,-.063,.021,1.,0.),
        (.044,.164,-.062,.025,1.,0.),
        (.044,.163,-.062,.035,.99,0.),
        (.042,.155,-.061,.05,.90,0.),
        (.039,.139,-.06,.059,.88,0.),
        (.037,.102,-.058,.065,.83,0.),
        (.036,.077,-.056,.079,.67,0.),
        (.035,.056,-.055,.094,.51,0.),
        (.033,.041,-.053,.124,.17,0.),
        (.032,.033,-.052,.147,0.,.002),
        (.033,.029,-.054,.17,0.,.007),
        (.036,.027,-.059,.196,0.,.012),
        (.040,.027,-.065,.218,0.,.016),
        (.042,.028,-.067,.225,0.,.017),
        (.039,.025,-.065,.23,0.,.017),
        (.018,.006,-.044,.228,0.,.017),
    ])
    @lru_cache(None)
    def row(t):
        return spline(rows, t/(len(rows)-1))
    def p(t,a,extra=0):
        width, fore, rear, y, weight, tilt = row(t)
        sole = 1.-ease((t-7)/5.)
        z = (fore+rear)/2+((fore-rear)/2+extra)*signed(cos(a),1-.18*sole)
        full = (.72+.34*ease((z-.017)/.073)-.21*ease((z-.117)/.049))
        x = (width*(1.-sole+sole*full)+extra)*signed(sin(a),1.-.24*sole)
        x -= .005*sole*ease((z-.084)/.082)
        # A shallow V at the front of the boot and a raised outer topline.
        y += weight*arch(z) + tilt*(sin(a)-.56*max(0.,cos(a))**3)
        # Tilt the shaft with each leg. The rear leg angles forward more steeply.
        x -= (.011 if s<0 else .005) * ease((y-.115)/.139)
        z += (.017 if s<0 else -.004) * ease((y-.104)/.141)
        return world(x,y,z)
    def vamp(u,v):
        return gradient([(0,INK),(.11,'#322746'),(.16,INK),(.22,'#443763'),
                         (.34,'#302a53'),(.409,INDIGO),(.44,NAVY),
                         (.61,'#39305e'),(.7,LEATHER),(.84,NAVY),
                         (.91,INDIGO),(1,INK)],v)
    surface(lambda u,v:p(v*18,s*TAU*u),32,36,vamp,wrap=True,group='Base',
            shine=.36,label='Heeled boots')
    def underside(u,v):
        toe = p(0,s*TAU*u)
        mid = origin + np.array([0.,0.,.05])
        d = v*toe + (1.-v)*mid
        d[1] = arch((transform.T@(d-origin))[2])
        return d
    surface(underside,32,9,INK,wrap=True,group='Base')
    # Flared heel. Two embedded gold bands frame the leather.
    heel = [(0.,.023,.022,-.035),(.006,.024,.023,-.035),
            (.011,.023,.022,-.035),(.024,.022,.022,-.034),
            (.039,.025,.026,-.034),(.052,.025,.022,-.034)]
    def heelpoint(u,v):
        y,w,d,z = spline(heel,v)
        return world(w*signed(sin(s*TAU*u),.75),y,z+d*signed(cos(s*TAU*u),.75))
    surface(heelpoint,16,10,lambda u,v: gradient([
            (0.,INK),(.24,NAVY),(.33,GOLD),(.43,LEATHER),(1.,INK)],v),
            wrap=True,group='Base',shine=.3)
    surface(lambda u,v:(1-v)*world(0.,0.,-.035)+v*heelpoint(u,0),
            16,1,INK,wrap=True,group='Base')

    def band(t,b,color,ex=.001,n=32,steps=1):
        surface(lambda u,v:p(t+(b-t)*v,s*TAU*u,ex),n,steps,color,wrap=True,
                group='Base',shine=.4)
    def stitch(path,radius=.0015,color=GOLD,h=.002):
        tube([p(t,a,h) for t,a in path],radius,color,5,group='Base',shine=.38)
    band(1.91,2.34,GOLD)
    band(2.37,2.92,LEATHER)
    band(11.41,12.35,INK,.0025,steps=2)
    band(11.38,11.53,GOLD,.0031)
    band(12.24,12.38,GOLD,.0031)
    band(15.,16.8,LEATHER,.0015,steps=3)
    band(15.,15.25,GOLD,.0024)
    band(15.6,16.,TEAL,.0023)
    band(16.49,16.9,LIGHTGOLD,.0022)
    # Two-tone front gusset and gold clasps.
    surface(lambda u,v:p(9.2+5.8*v, s*(u-.5)*(1.4-.47*v),.0013),
            8,12,lambda u,v: mix('#134868',TEAL,.55*sin(pi*u)),
            group='Base',shine=.3)
    for k in (-1,1):
        stitch([(9.2+j*.58,k*(.70-.0235*j)) for j in range(11)])
        for t in (12.55,13.29,14.03):
            stitch([(t+.16*j,k*(.49-.245*j)) for j in range(5)],.0011,LIGHTGOLD,.0027)
        stitch([(7.35-.35*j,k*(j*.19)) for j in range(11)],.00115,
               color=GOLD,h=.0011)
        stitch([(7.59-.35*j,k*(j*.19)) for j in range(11)],.001,
               color=TEAL,h=.0011)
    # Central star and stone on the ankle strap.
    at = lambda x,y,h: p(11.83+.8*y,s*x*.39,.003+h)
    enamel(at,LIGHTGOLD)
    ell(at(0.,0.,.004),(.005,.007,.004),TEAL,10,5,group='Base',shine=.7)
    enamel(lambda x,y,h:p(15.85+.97*y,s*x*.28,h+.003),GOLD)


def build():
    for s in (-1,1):
        sleeves(s)
        leg(s)
    Pattern.frame.cache_clear()
