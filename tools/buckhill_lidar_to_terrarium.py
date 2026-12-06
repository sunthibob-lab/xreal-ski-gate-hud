#!/usr/bin/env python3
# Builds app/src/main/assets/terrain/buckhill from the USGS 3DEP 1 m DEM GeoTIFF:
#   curl -O https://prd-tnm.s3.amazonaws.com/StagedProducts/Elevation/1m/Projects/MN_CentralMissRiver_B22/TIFF/USGS_1M_15_x47y496_MN_CentralMissRiver_B22.tif
#   pip install numpy pillow tifffile imagecodecs
#   python3 tools/buckhill_lidar_to_terrarium.py USGS_1M_15_x47y496_MN_CentralMissRiver_B22.tif android/app/src/main/assets/terrain/buckhill 17 44.7180,-93.2930,44.7290,-93.2780
# Resample the USGS 3DEP 1 m DEM (UTM 15N, NAVD88) to Terrarium-encoded Web-Mercator PNG tiles.
import sys, os, math, numpy as np, tifffile
from PIL import Image
src, out, z = sys.argv[1], sys.argv[2], int(sys.argv[3])
S,W,N,E = [float(v) for v in sys.argv[4].split(',')]
X0,Y0 = 469993.99997362506, 4960006.000355054   # top-left corner of the GeoTIFF, metres
a=6378137.0; f=1/298.257222101; k0=0.9996; e2=f*(2-f); ep2=e2/(1-e2)
def utm(lat,lon,zone=15):
    lon0=math.radians(-183+6*zone); phi=np.radians(lat); lam=np.radians(lon)
    s=np.sin(phi); N_=a/np.sqrt(1-e2*s*s); T=np.tan(phi)**2; C=ep2*np.cos(phi)**2; A=np.cos(phi)*(lam-lon0)
    M=a*((1-e2/4-3*e2**2/64-5*e2**3/256)*phi-(3*e2/8+3*e2**2/32+45*e2**3/1024)*np.sin(2*phi)+(15*e2**2/256+45*e2**3/1024)*np.sin(4*phi)-(35*e2**3/3072)*np.sin(6*phi))
    x=k0*N_*(A+(1-T+C)*A**3/6+(5-18*T+T*T+72*C-58*ep2)*A**5/120)+500000
    y=k0*(M+N_*np.tan(phi)*(A*A/2+(5-T+9*C+4*C*C)*A**4/24+(61-58*T+T*T+600*C-330*ep2)*A**6/720))
    return x,y
def px(lon): return (lon+180)/360*256*2**z
def py(lat): r=math.radians(lat); return (1-math.log(math.tan(r)+1/math.cos(r))/math.pi)/2*256*2**z
tx0,tx1=int(px(W)//256),int(px(E)//256); ty0,ty1=int(py(N)//256),int(py(S)//256)
d=tifffile.TiffFile(src).pages[0].asarray()
n=0
for tx in range(tx0,tx1+1):
  for ty in range(ty0,ty1+1):
    gx,gy=np.meshgrid(np.arange(256)+0.5+tx*256, np.arange(256)+0.5+ty*256)
    lon=gx/(256*2**z)*360-180; lat=np.degrees(np.arctan(np.sinh(np.pi*(1-2*gy/(256*2**z)))))
    x,y=utm(lat,lon)
    c=x-X0-0.5; r=Y0-y-0.5   # pixel-centre coordinates
    c0=np.floor(c).astype(int); r0=np.floor(r).astype(int); fc=c-c0; fr=r-r0
    v=lambda rr,cc: d[rr,cc].astype(np.float64)
    h=v(r0,c0)*(1-fc)*(1-fr)+v(r0,c0+1)*fc*(1-fr)+v(r0+1,c0)*(1-fc)*fr+v(r0+1,c0+1)*fc*fr
    bad=(d[r0,c0]<-1000)|(d[r0,c0+1]<-1000)|(d[r0+1,c0]<-1000)|(d[r0+1,c0+1]<-1000)
    if bad.any(): print('nodata in', tx,ty, bad.sum())
    q=np.round((h+32768)*256).astype(np.int64)
    rgb=np.stack([(q>>16)&255,(q>>8)&255,q&255],-1).astype(np.uint8)
    os.makedirs(f'{out}/{z}/{tx}',exist_ok=True)
    Image.fromarray(rgb,'RGB').save(f'{out}/{z}/{tx}/{ty}.png',optimize=True); n+=1
print('tiles',n,'x',tx0,tx1,'y',ty0,ty1, 'range', )
