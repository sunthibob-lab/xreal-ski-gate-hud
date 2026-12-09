#!/usr/bin/env python3
# Builds app/src/main/assets/terrain/buckhill_dnr from the Minnesota DNR 2011 Twin Cities metro lidar
# (Dakota County LAZ tiles that cover Buck Hill):
#   B=https://resources.gisdata.mn.gov/pub/data/elevation/lidar/county/dakota/laz
#   curl -O $B/4342-09-23_c.laz -O $B/4342-09-24_d.laz
#   pip install numpy pillow 'laspy[lazrs]'
#   python3 tools/buckhill_dnr_lidar_to_terrarium.py android/app/src/main/assets/terrain/buckhill_dnr 17 \
#       44.7180,-93.2930,44.7290,-93.2780 4342-09-23_c.laz 4342-09-24_d.laz
#
# Points: NAD83 / UTM 15N, NAVD88 metres. Ground = ASPRS class 2 (ground) and 8 (model key points,
# a thinned subset of ground in this delivery). Each 1 m cell gets the mean height of the ground
# points inside it. Empty cells (under buildings, dense trees, water) are filled from the ground
# points of neighbouring cells by repeated 3x3 averaging; the share of filled cells is printed so
# the documentation can state it. The 1 m grid is then resampled exactly like the USGS tiles
# (bilinear, Web-Mercator, Terrarium encoding).
import sys, os, math, numpy as np, laspy
from PIL import Image
out, z = sys.argv[1], int(sys.argv[2])
S, W, N, E = [float(v) for v in sys.argv[3].split(',')]
files = sys.argv[4:]

a = 6378137.0; f = 1/298.257222101; k0 = 0.9996; e2 = f*(2-f); ep2 = e2/(1-e2)
def utm(lat, lon, zone=15):
    lon0 = math.radians(-183+6*zone); phi = np.radians(lat); lam = np.radians(lon)
    s = np.sin(phi); N_ = a/np.sqrt(1-e2*s*s); T = np.tan(phi)**2; C = ep2*np.cos(phi)**2; A = np.cos(phi)*(lam-lon0)
    M = a*((1-e2/4-3*e2**2/64-5*e2**3/256)*phi-(3*e2/8+3*e2**2/32+45*e2**3/1024)*np.sin(2*phi)+(15*e2**2/256+45*e2**3/1024)*np.sin(4*phi)-(35*e2**3/3072)*np.sin(6*phi))
    x = k0*N_*(A+(1-T+C)*A**3/6+(5-18*T+T*T+72*C-58*ep2)*A**5/120)+500000
    y = k0*(M+N_*np.tan(phi)*(A*A/2+(5-T+9*C+4*C*C)*A**4/24+(61-58*T+T*T+600*C-330*ep2)*A**6/720))
    return x, y

# 1 m grid covering the lat/lon box with a margin.
cx, cy = utm(np.array([S, S, N, N]), np.array([W, E, W, E]))
X0 = math.floor(cx.min()) - 20; X1 = math.ceil(cx.max()) + 20
Y0 = math.floor(cy.min()) - 20; Y1 = math.ceil(cy.max()) + 20
nx, ny = X1-X0, Y1-Y0
acc = np.zeros((ny, nx)); cnt = np.zeros((ny, nx))
for fn in files:
    l = laspy.read(fn)
    c = np.asarray(l.classification); g = (c == 2) | (c == 8)
    x = np.asarray(l.x)[g]; y = np.asarray(l.y)[g]; h = np.asarray(l.z)[g]
    col = np.floor(x-X0).astype(int); row = np.floor(Y1-y).astype(int)
    ok = (col >= 0) & (col < nx) & (row >= 0) & (row < ny)
    np.add.at(acc, (row[ok], col[ok]), h[ok]); np.add.at(cnt, (row[ok], col[ok]), 1)
have = cnt > 0
print('cells', nx*ny, 'with ground points', int(have.sum()), f'({100*have.mean():.1f}%)')
dem = np.where(have, acc/np.maximum(cnt, 1), 0.0); w = have.astype(float)
filled = ~have
it = 0
while (w == 0).any():
    it += 1
    pd = np.pad(dem*w, 1); pw = np.pad(w, 1)
    sd = sum(pd[1+dy:1+dy+ny, 1+dx:1+dx+nx] for dy in (-1, 0, 1) for dx in (-1, 0, 1))
    sw = sum(pw[1+dy:1+dy+ny, 1+dx:1+dx+nx] for dy in (-1, 0, 1) for dx in (-1, 0, 1))
    new = (w == 0) & (sw > 0)
    dem[new] = sd[new]/sw[new]; w[new] = 1
    if it > 500: raise SystemExit('could not fill the grid')
print('filled cells', int(filled.sum()), f'({100*filled.mean():.1f}%)', 'iterations', it)

def px(lon): return (lon+180)/360*256*2**z
def py(lat): r = math.radians(lat); return (1-math.log(math.tan(r)+1/math.cos(r))/math.pi)/2*256*2**z
tx0, tx1 = int(px(W)//256), int(px(E)//256); ty0, ty1 = int(py(N)//256), int(py(S)//256)
n = 0
for tx in range(tx0, tx1+1):
    for ty in range(ty0, ty1+1):
        gx, gy = np.meshgrid(np.arange(256)+0.5+tx*256, np.arange(256)+0.5+ty*256)
        lon = gx/(256*2**z)*360-180; lat = np.degrees(np.arctan(np.sinh(np.pi*(1-2*gy/(256*2**z)))))
        x, y = utm(lat, lon)
        c = x-X0-0.5; r = Y1-y-0.5   # cell-centre coordinates
        c0 = np.clip(np.floor(c).astype(int), 0, nx-2); r0 = np.clip(np.floor(r).astype(int), 0, ny-2)
        fc = np.clip(c-c0, 0, 1); fr = np.clip(r-r0, 0, 1)
        h = dem[r0, c0]*(1-fc)*(1-fr)+dem[r0, c0+1]*fc*(1-fr)+dem[r0+1, c0]*(1-fc)*fr+dem[r0+1, c0+1]*fc*fr
        q = np.round((h+32768)*256).astype(np.int64)
        rgb = np.stack([(q >> 16) & 255, (q >> 8) & 255, q & 255], -1).astype(np.uint8)
        os.makedirs(f'{out}/{z}/{tx}', exist_ok=True)
        Image.fromarray(rgb, 'RGB').save(f'{out}/{z}/{tx}/{ty}.png', optimize=True); n += 1
print('tiles', n, 'x', tx0, tx1, 'y', ty0, ty1)
