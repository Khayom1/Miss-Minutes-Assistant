"""Tailoring for the midnight star dress. Coordinates in metres."""
from atelier import *

DEEP = '#202048'
TAILOR = '#46468a'
JADE = '#097584'
SILK = '#38ded2'
PEARL = '#fffbf0'
BRASS = '#bf6741'
FOG = '#d2c3dc'
TAU = 2 * pi


def _lerp(a, b, t):
    return a + (b - a) * t


def _shade(t):
    return max(0, min(t, 1))


def _bell(x, width):
    return exp(-(x / width) ** 2)


def _ang(u):
    return TAU * (u - .5)


def _swatch(a, y, bias=0):
    return mix(DEEP, TAILOR, _shade(.22 + .42 * cos(a * 3) ** 2 +
                                   .22 * _bell(y - 1.245, .03) + bias))


def _wire(path, n, radius, col=GOLD, sides=5, **kw):
    tube([path(i/n) for i in range(n+1)], radius, col, sides=sides, **kw)


# The front and back have different profiles. A shallow dart separates
# the two curved front panels but keeps tension across the fabric.
_PATTERN = np.array([
    # height, half-width, half-depth, z-centre, dart depth
    (1.015, .14, .093, -.003, 0),
    (1.048, .125, .088, 0, 0),
    (1.072, .122, .086, 0, 0),
    (1.108, .127, .089, .001, .001),
    (1.141, .135, .096, .004, .006),
    (1.170, .144, .105, .009, .013),
    (1.195, .153, .116, .013, .018),
    (1.222, .16, .121, .014, .018),
    (1.245, .162, .119, .013, .016),
    (1.265, .162, .111, .012, .012),
    (1.287, .16, .104, .007, .007),
    (1.312, .167, .093, .004, .004),
    (1.338, .179, .078, .001, 0),
    (1.35, .175, .072, .000, 0),
    (1.36, .151, .068, .000, 0),
    (1.372, .104, .061, .000, 0),
    (1.384, .061, .057, .000, 0),
    (1.419, .056, .055, .000, 0),
]).T


def _profile(y):
    return [np.interp(y, _PATTERN[0], v) for v in _PATTERN[1:]]


def _body(a, y, lift=0):
    w, d, z, dart = _profile(y)
    c, s = cos(a), sin(a)
    form = dart * max(0, c) * (1.7 * _bell(abs(s) - .49, .35) +
                                .14 * _bell(s, .15))
    return np.array([(w + lift) * s, y, z + (d + lift) * c + form])


def _front(x, y, lift=0):
    a = asin(np.clip(x/_profile(y)[0], -.995, .995))
    p = _body(a, y)
    p[2] += lift
    return p


def _seam(a):
    f = abs(a)
    return 1.216 + .047 * _bell(f - .49, .43) - .016 * _bell(f, .2) + .03 * _bell(f - pi, .42)


def _bodice():
    # Sweetheart-line jacquard and pleated silk shoulder yoke share a seam.
    def main(u, v):
        a = _ang(u)
        return _body(a, _lerp(1.023, _seam(a), v))

    def color(u, v):
        a = _ang(u)
        bias = -.29 * _bell(v, .36) - .23 * _bell(v - 1, .095)
        bias -= .56 * _bell(a, .33) + .42 * _bell(abs(a)-pi, .37)
        return _swatch(a, main(u, v)[1], bias)

    surface(main, 64, 21, color, wrap=True, shine=.19, label='Midnight jacquard')
    def blouse(u, v):
        a = _ang(u)
        y = _lerp(_seam(a), 1.374, v)
        return _body(a, y, .0016 * sin(24 * a) * sin(pi * v))

    def pearl(u, v):
        a = _ang(u)
        return mix(FOG, IVORY, _shade(.5 + .41*sin(pi*v) - .42*cos(24*a)*sin(pi*v)
                    - .16*cos(a)**4 - .34 * _bell(v, .13)))

    surface(blouse, 72, 16, pearl, wrap=True, shine=.12, label='Silk yoke')
    surface(lambda u, v: _body(_ang(u), _seam(_ang(u))-.012+.014*v, .002),
            80, 1, lambda u, v: mix(INK, '#555599', v), wrap=True)
    surface(lambda u, v: _body(_ang(u), _seam(_ang(u))-.003+.005*v, .0034),
            80, 2, lambda u,v: mix(GOLD, LIGHTGOLD, sin(pi*v)), wrap=True, shine=.6)
    # Princess seams and sweeping gold inlays on both sides.
    for side in (-1, 1):
        def trim(t, width, lift):
            a = .51+.32*(1-t)**1.4 - .11*sin(pi*t) + width
            return _body(side*a, _lerp(1.064, _seam(.51), t), lift)
        surface(lambda u,v: trim(v,(u-.5)*.155*side,.002), 3, 17,
                lambda u,v: mix(INK, NAVY, sin(pi*u)))
        _wire(lambda t:trim(t, -.066, .003), 17, .00155, GOLD, shine=.6)
        _wire(lambda t:trim(t, .066, .003), 17, .0009, '#d59656', sides=4)
        _wire(lambda t:_body(side*(.95+.13*t), 1.07+.14*t, .002),
              10, .0018, INK, sides=4)
        # Front and rear openings.
        for a, direction in [(0,1), (pi,-1)]:
            def binding(t, offset):
                return _body(a+side*(.15+.072*t+offset), 1.075+(.126 if direction==1 else .16)*t, .003)
            _wire(lambda t:binding(t,0), 13, .0023, GOLD, shine=.42)
            _wire(lambda t:binding(t,.035), 13, .0010, '#a47568', sides=4)
            for i in range(5):
                ym = 1.095+i*(.024 if direction==1 else .031)
                p = _body(a+side*(.154+.014*i), ym, .0055)
                ell(p, (.0046,.0046,.0032), LIGHTGOLD, n=7, m=4, shine=.6)
                if i<4:
                    def cross(t):
                        ang = side*_lerp(.154+.014*i,-.168-.014*i,t)
                        return _body(a+ang, ym+t*(.024 if direction==1 else .031), .0055+.001*side)
                    _wire(cross, 6, .0017, '#96ddd2' if direction==1 else '#b09dcc', sides=4)
    # Gold-edged fitted collar and petal lapels.
    def collar(u,v):
        a = _ang(u)
        y = _lerp(1.369-.006*cos(a)**6, 1.414, v)
        return _body(a, y, .003+.003*v**3)
    surface(collar, 40, 7, lambda u,v:mix(NAVY, INK, 1-v), wrap=True, shine=.1)
    for d in [.012, .90]:
        surface(lambda u,v:collar(u,d+.084*v)+np.array([.001*sin(_ang(u)),0,.001*cos(_ang(u))]),
                40, 1, GOLD, wrap=True, shine=.6)
    for side in (-1,1):
        def lapel(u,v):
            if side<0:
                u=1-u
            a = side * (.55*(1-v)+(.1+u*1.5)*v)
            y = 1.297 + .062*v + .007*sin(pi*v)*(2*u-1)
            return _body(a, y, .005+.009*sin(pi*v)*u)
        surface(lapel,12,10,lambda u,v:mix('#dfd3e3',PEARL,.75*v+.18*sin(pi*u)))
        _wire(lambda v:lapel(0 if side<0 else 1,v),10,.0016,GOLD,shine=.38)
    star((0,1.382,.064),.012,LIGHTGOLD,depth=.004,shine=.7)


def _crystal(center, w, h, group='Body'):
    """A bezel with a raised hexagonal table and hand-coloured facets."""
    origin = np.array(center)
    outline = [(0,1),(-.91,.48),(-1,-.20), (0,-1), (1,-.20),(.91,.48)]
    for outer, inner, za, zb, palette in [
        (1.25,1.06,-.002,.005,[BRASS,GOLD,LIGHTGOLD,GOLD,BRASS,LIGHTGOLD]),
        (1.06,1,.005,.003,[GOLD,BRASS,GOLD,LIGHTGOLD,GOLD,BRASS]),
        (1,.58,.003,.011,['#198bab', JADE, MINT, TEAL, '#057284','#00688e']),
        (.58,.001,.011,.012,['#8bfce1','#40ead9','#55fcef',SILK,TEAL,'#5ff3e5'])]:
        for j in range(6):
            def vtx(index, scale, z):
                x, y = outline[index%6]
                return origin+np.array([x*w*scale,y*h*scale,z])
            quad=[vtx(j,outer,za),vtx(j+1,outer,za),vtx(j+1,inner,zb),vtx(j,inner,zb)]
            mesh(quad, [(0,1,2,3)], palette[j], group=group, shade=.26, shine=.4)
    star(origin+np.array([-.34*w,.32*h,.012]), w*.28, WHITE, group=group, depth=.0015, shade=.08)


def _ribbons():
    # Folded fishtail ribbons follow the curved blouse.
    for side in (-1,1):
        def tail(u, v, lift=0):
            w = u if side>0 else 1-u
            t = 1-v
            x = side*(.009+.048*t+.009*sin(pi*t)+(w-.5)*(.022+.019*t))
            y = 1.308-.126*t+(.018*(1-abs(w-.5)*2)+.01*w)*t**5
            z = .012+.007*cos(w*TAU+1.1*t)+.011*t**6
            return _front(x,y,z+lift)
        def satin(u,v):
            return mix(JADE,SILK,.47+.43*sin(2*pi*u+.7*v))
        surface(tail, 8, 16, satin, shine=.32)
        for edge in [0, .938]:
            surface(lambda u,v:tail(edge+u*.062,v,.0017),1,16,GOLD,shine=.53)
        surface(lambda u,v:tail(u,.035+.027*v,.0016),8,1,LIGHTGOLD,shine=.4)
        # A double shell with raised ends and an arched centre crease.
        def bow(u,v,back=False,offset=0):
            t = u if side>0 else 1-u
            x = side*(.007+(.092+.009*sin(v*pi)+.006*(v-.5))*t)
            span = .014+.026*(1-(1-t)**3)
            y = 1.308+.008*t+span*(2*v-1)
            bowLift = .024 + .007*sin(pi*t) + .006*sin(v*2.5*pi+1.6*t)
            return _front(x,y,bowLift+offset-(.012 if back else 0))
        def sheen(u,v):
            t = u if side>0 else 1-u
            return mix('#075274',SILK,_shade(.54+.3*sin(v*2.5*pi+1.6*t)+.28*sin(t*pi)-.32*(1-t)**4))
        surface(bow, 10, 10, sheen, shine=.38)
        end = 1 if side>0 else 0
        surface(lambda u,v:bow(1-u,v,True), 7,7, JADE)
        surface(lambda u,v:_lerp(bow(end,v),bow(end,v,True),u if side>0 else 1-u),
                1,10,'#086576')
        for edge in [0,1]:
            surface(lambda u,v:_lerp(bow(u,edge),bow(u,edge,True),v if edge>0 else 1-v),
                    10,1,JADE)
        _wire(lambda t:bow(end,t),10,.0016,LIGHTGOLD,shine=.6)
        for edge in [0,1]:
            _wire(lambda t:bow(t,edge),10,.0013,GOLD,shine=.6)
        surface(lambda u,v:bow(abs(end-.075-u*.025),v,offset=.0015),1,10,
                '#f7efb6',shade=.35)
    c = _front(0,1.302,.045)
    ell(c-[0,0,.013],(.027,.026,.016),JADE,n=14,m=8)
    _crystal(c,.017,.024)
    ell(c+[0,-.036,.003],(.004,.006,.004),IVORY,n=8,m=5,shine=.5)


def _skirt(a, y, lift=0):
    t = (1.077-y)/.256
    fold = 14*a - .38*t
    crease = .014*cos(fold) - .004*cos(2*fold) + .0025*sin(2*fold)
    # Folds release progressively from the waist.
    drape = max(.0,t)**1.45 * crease
    r = .124 + .138*t + .008*sin(pi*t)**2 + drape + lift
    d = .089 + .115*t + .005*sin(pi*t)**2 + drape + lift
    return np.array([r*sin(a),y,d*cos(a)-.012*t])


def _hem(a):
    return .821+.008*cos(a)-.006*cos(14*a-.38)+.004*sin(3*a)


def _flare(a, y, lift=0):
    t = _shade((.878-y)/.112)
    phase = 28*a-.67
    crease = (.011*sin(phase)+.005*cos(14*a-.38))*t
    r = .213+.051*t + crease + lift
    d = .157+.053*t + crease + lift
    return np.array([r*sin(a),y,d*cos(a)-.012])


def _ruffle(a):
    return .764+.008*cos(a)-.005*cos(14*a-.38)+.004*sin(3*a)+.006*cos(28*a-.7)


def _frill(a):
    return _hem(a)-.027+.004*sin(28*a-.6)


def _embroidery(fn, x, y, w, h, color, inset):
    # Four-pointed glint following a curved fabric panel.
    verts=[fn(x,y)]
    for i in range(8):
        ang = pi*i/4
        r = inset if i%2 else 1
        verts.append(fn(x-r*w*sin(ang), y+r*h*cos(ang)))
    mesh(verts,[(0,i+1,(i+1)%8+1) for i in range(8)], color, group='Base', shade=.32, shine=.15)


def _petticoat():
    def lower(u,v):
        a=_ang(u)
        y=_lerp(_ruffle(a), .878, v)
        return _flare(a,y)
    def upper(u,v):
        a=_ang(u)
        y=_lerp(_frill(a),.878,v)
        return _flare(a,y,.008*(1-v))
    surface(lower, 168, 6,
            lambda u,v:mix('#ac97b3', IVORY, _shade(.95 - .85*v+.2*sin(28*_ang(u)))),
            wrap=True, group='Base', label='Scalloped petticoat')
    surface(lambda u,v:_flare(_ang(u),_ruffle(_ang(u))+.003+.003*v,.0016),
            168,1,'#ffd59e',wrap=True,group='Base')
    surface(upper, 168, 5,
            lambda u,v:mix('#165274', SILK, _shade(.8-.8*v+.21*cos(28*_ang(u)))),
            wrap=True, group='Base', shine=.18, label='Sea glass underskirt')
    surface(lambda u,v:_flare(_ang(u),_frill(_ang(u))+.003+.003*v,.009),
            168,1,MINT,wrap=True,group='Base')
    # Close the lining under the upper hem and at the hips.
    surface(lambda u,v:_lerp(lower(u,1), _skirt(_ang(u),.902,-.007), v),
            112,1, INK,wrap=True,group='Base')
    surface(lambda u,v:_lerp(_skirt(_ang(u),_hem(_ang(u))),upper(u,.28),v),
            168,1, '#1a143e',wrap=True,group='Base')
    surface(lambda u,v:_lerp(upper(u,0),lower(u,.25),v),168,1, JADE,wrap=True,group='Base')
    surface(lambda u,v:_lerp(_skirt(_ang(u),.926,-.007),np.array([0,.935,0]),v),
            56,1, INK,wrap=True,group='Base')


def _pleats():
    def cloth(u,v):
        a = _ang(u)
        return _skirt(a,_lerp(_hem(a),1.077,v))

    def silk(u,v):
        a = _ang(u)
        wave = cos(14*a - .38*(1-v))
        glow = .41 + .31*wave + .12*sin(pi*v) - .39*v**4
        c = mix('#1d1944','#525292',_shade(glow))
        return mix(c, '#16758a',.65*(1-v)**7)
    surface(cloth,140,12,silk,wrap=True,group='Base',shine=.16,label='Fourteen satin gores')

    def braid(u,v):
        a = _ang(u)
        return _skirt(a, _hem(a)+.005+.007*v, .002)
    surface(braid,140,2,lambda u,v:mix(GOLD,LIGHTGOLD,sin(pi*v)), wrap=True,
            group='Base',shine=.36)
    surface(lambda u,v:_skirt(_ang(u),_hem(_ang(u))+.016+.002*v,.002),140,1,
            '#f4b474',wrap=True,group='Base')
    # Double arched gilt border and a graduated repeat of shooting stars.
    def arch(u,v):
        a = _ang(u)
        f = (.5 + .5*cos(14*a-.38))
        return _skirt(a,_hem(a)+.023+.05*f**.6+.0025*v,.002)
    surface(arch,140,1,'#f2bc76',wrap=True,group='Base',shade=.52)
    for i in range(14):
        a = (i*TAU+.38)/14
        def sparkle(x,y):
            return _skirt(x,y,.0038)
        _embroidery(sparkle,a,_hem(a)+.045,.062,.022,LIGHTGOLD,.3)
        _embroidery(sparkle,a,_hem(a)+.045,.021,.01,TEAL,.61)
        for j,c in enumerate([GOLD, SILK]):
            mid = a+pi/14
            _embroidery(sparkle,mid,_hem(mid)+.037+.018*j,.034-.012*j,
                        .011-.005*j,c,.49)
        _embroidery(sparkle,a,_hem(a)+.08,.017,.005,IVORY,.64)


def _belt():
    def edge(a):
        return 1.045-.022*_bell(a,.36)-.009*_bell(abs(a)-pi,.42)
    def at(a,y,lift=0):
        t = (1.081-y)/.053
        w=.13+.031*t**1.5+lift
        d=.094+.025*t**1.5+lift
        return np.array([w*sin(a),y,d*cos(a)-.003*t])
    def sash(u,v,h=0):
        a = _ang(u)
        return at(a,_lerp(edge(a),1.081,v),h)
    surface(sash,64,8,lambda u,v:mix('#1c1841','#41417e',.33+.54*sin(v*pi)),
            wrap=True,group='Base',shine=.17,label='Dipped belt')
    surface(lambda u,v:sash(u,.31+.4*v,.0015),64,3,
            lambda u,v:mix('#105071','#278694',sin(pi*v)),wrap=True,group='Base')
    for low in [0,.898]:
        surface(lambda u,v:sash(u,low+.102*v,.002),64,2,
                lambda u,v:mix(GOLD,LIGHTGOLD,sin(pi*v)),wrap=True,group='Base',shine=.4)
    for side in [-1,1]:
        for j in range(2):
            def chain(t):
                a=side*(.17+1.47*t)
                y=1.049-(.033+.017*j)*sin(pi*t)+.01*t
                return _skirt(a,y,.012-.004*t)
            _wire(chain,21,.0017,GOLD,sides=4,group='Base',shine=.5)
            for t in [.19,.38,.62,.81]:
                ell(chain(t),(.0037,.0037,.0037),LIGHTGOLD,n=6,m=4,group='Base',shine=.45)
            center=chain(.50)
            medallion=rotY(side*.91)
            ell(center, (.008,.009,.004), GOLD, n=8,m=4,rot=medallion,group='Base',shine=.65)
            if j==1:
                # A pair of drops hung from the lower chain.
                a=side*.905
                _embroidery(lambda x,y:_skirt(x,y,.012),a,center[1]-.023,.064,.021,GOLD,.6)
                _embroidery(lambda x,y:_skirt(x,y,.013),a,center[1]-.023,.039,.014,TEAL,.6)
    center=np.array([0,1.054,.121])
    ell(center-[0,0,.015], (.031,.022,.015), BRASS, n=12, m=6, group='Base', shine=.45)
    star(center,.041,GOLD,ratio=.51,depth=.008,points=4,group='Base',shine=.43)
    star(center+[0,0,.005],.032,LIGHTGOLD,ratio=.56,depth=.007,points=4,angle=pi/4,
         group='Base',shine=.35)
    _crystal(center+[0,0,.012],.011,.017,group='Base')


def _train():
    # A pair of flared streamers over the rear skirt, each cut on the bias.
    # The panels fan out from the belt, then twist as they taper.
    for side in (-1,1):
        def at(u,v,h=0):
            t=1-v
            w=u if side>0 else 1-u
            base=1.049
            y=_lerp(base,.453+.18*abs(w-.52)+.047*w,t)
            angle=pi+side*(.9-.83*w)
            start=_skirt(angle, min(base,max(.81,y)), .009+.034*_shade((.958-y)/.14))
            amt=_shade((.81-y)/.31)
            sway=.124*amt+.035*sin(pi*amt)
            x=start[0]-side*(sway+.023*sin(2*pi*amt)*w)
            z=start[2]-.026*amt-.010*sin(pi*amt+w*TAU)*t-h
            return np.array([x,y,z])
        def velvet(u,v):
            w=u if side>0 else 1-u
            base=mix(INK,'#4d487e',.5+.45*sin(TAU*w+v*2))
            return mix(base,'#2e9f9f',.73*(1-v)**3)
        surface(at,20,25,velvet,group='Base',shine=.21)
        for lo in [0,.966]:
            for h in (-.0025,.0025):
                surface(lambda u,v:at(lo+.034*u,v,h),1,25,GOLD,group='Base',shade=.65)
        for lo in [0,.026]:
            for h in (-.0025,.0025):
                surface(lambda u,v:at(u,lo+.012*v,h),20,1,GOLD,group='Base',shade=.65)
        for sign in [-1,1]:
            for v,sz in [(.124,1),(.235,.39),(.30,.22)]:
                _embroidery(lambda x,y:at(x,y,sign*.006),.5,v,.143*sz,.078*sz,LIGHTGOLD,.34)
            _embroidery(lambda x,y:at(x,y,sign*.009),.5,.124,.072,.045,TEAL,.42)


def build():
    _bodice()
    _ribbons()
    _pleats()
    _petticoat()
    _belt()
    _train()
