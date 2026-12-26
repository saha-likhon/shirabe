from PIL import Image, ImageDraw, ImageFont, ImageFilter
import numpy as np, os
from scipy import ndimage as N
im=Image.open(os.path.join(os.path.dirname(os.path.abspath(__file__)),'badge-original.webp')).convert('RGB'); a=np.asarray(im).astype(float); print(im.size)
r,g,b=a[...,0],a[...,1],a[...,2]
k=1254/im.width
red=(r>62)&(r>g*1.7)&(r>b*1.35)
lab,n=N.label(N.binary_closing(red,iterations=3)); big=np.argmax(N.sum(red,lab,range(1,n+1)))+1
m=N.binary_fill_holes(lab==big); m=N.binary_opening(m,iterations=4); m=N.gaussian_filter(m.astype(float),7)>0.52
s=N.gaussian_filter(m.astype(float),1.6); al=np.clip((s-0.42)/0.34,0,1)
ys,xs=np.where(m); print(xs.min(),xs.max(),ys.min(),ys.max(),m.mean())
# edge pixels take their colour from inside, so that no dark rim remains
inner=N.binary_erosion(m,iterations=3); idx=N.distance_transform_edt(~inner,return_distances=False,return_indices=True); col=np.where(inner[...,None],a,a[idx[0],idx[1]])
rgba=np.dstack([col,al*255]).astype('uint8'); p=8
box=(xs.min()-p,ys.min()-p,xs.max()+p,ys.max()+p); cut=Image.fromarray(rgba).crop(box); w=max(cut.size); sq=Image.new('RGBA',(w,w)); sq.paste(cut,((w-cut.width)//2,(w-cut.height)//2))
# cloth: the free strip at the top, mirrored downwards
strip=im.crop((0,0,im.width,int(130*im.width/1254))); h=strip.height; cloth=Image.new('RGB',im.size)
f=strip.transpose(Image.FLIP_TOP_BOTTOM); y=0; i=0
while y<im.height: cloth.paste(strip if i%2==0 else f,(0,y)); y+=h; i+=1
c=np.asarray(cloth).astype(float); low=np.dstack([N.gaussian_filter(c[...,q],60,mode='reflect') for q in range(3)]); yy,xx=np.mgrid[0:im.height,0:im.width]; v=1.12-0.42*np.hypot(xx/im.width-.5,yy/im.height-.45); cloth=Image.fromarray(np.clip((c-low+low.mean((0,1)))*v[...,None],0,255).astype('uint8'))
def on(size,share,W=None,H=None,x=.5,y=.5):
    W=W or size; H=H or size; bg=cloth.crop((0,0,int(im.width),int(im.width*H/W))).resize((W,H),Image.LANCZOS).convert('RGBA'); d=int(H*share); bd=sq.resize((d,d),Image.LANCZOS); sh=Image.new('RGBA',(W,H)); px,py=int(W*x-d/2),int(H*y-d/2); sh.paste((0,0,0,170),(px+d//60,py+d//28),bd.getchannel('A')); bg.alpha_composite(sh.filter(ImageFilter.GaussianBlur(d/34))); bg.alpha_composite(bd,(px,py)); return bg
P=os.path.join(os.path.dirname(os.path.abspath(__file__)),'../../')
# in the app
sq.resize((512,512),Image.LANCZOS).save(P+'shared/res/raw/badge.webp',quality=92,method=6)
# desktop icons
for n in (16,24,32,48,64,128,256,512): sq.resize((n,n),Image.LANCZOS).save(P+f'desktop/icons/{n}.png')
sq.resize((256,256),Image.LANCZOS).save(P+'desktop/icons/bbm-play.ico',sizes=[(n,n) for n in (16,20,24,32,40,48,64,128,256)])
# Android: the badge in front, the cloth behind, 432 px for the 108 dp of an adaptive icon
R=P+'android/src/main/res/'; os.makedirs(R+'drawable-nodpi',exist_ok=True)
F=Image.new('RGBA',(432,432)); d=int(432*.56); bd=sq.resize((d,d),Image.LANCZOS); sh=Image.new('RGBA',(432,432)); o=(432-d)//2; sh.paste((0,0,0,170),(o+3,o+9),bd.getchannel('A')); F.alpha_composite(sh.filter(ImageFilter.GaussianBlur(7))); F.alpha_composite(bd,(o,o)); F.save(R+'drawable-nodpi/ic_front.webp',quality=92); cloth.resize((432,432),Image.LANCZOS).save(R+'drawable-nodpi/ic_back.webp',quality=88)
sq.resize((288,288),Image.LANCZOS).save(R+'drawable-nodpi/ic_badge.webp',quality=92)
bn=on(0,.62,1280,720,.235,.5); dr=ImageDraw.Draw(bn); fo=[x for x in os.popen('find '+P+'shared -name "figtree_800*"').read().split()][0]; dr.text((565,360),'BBM-play',font=ImageFont.truetype(fo,140),fill='white',anchor='lm'); bn.convert('RGB').resize((640,360),Image.LANCZOS).save(R+'drawable-nodpi/tv_banner.webp',quality=90)
