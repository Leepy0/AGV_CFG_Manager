# 아이콘 2B(타워 램프·비상정지 스위치 뺀 것)를 Android 벡터와 미리보기 SVG 로 같이 뽑는다.
# 등각 투영이 skew 라서 Android group 변환으로는 못 쓴다 → 좌표를 미리 계산해 경로에 굽는다.
import pathlib, sys

S = .86; CX = 54; CY = 58; A = .866 * S; B = .5 * S
L = 22; W = 15; Z0 = 3; Z1 = 14
K = .5523

def floor(z): return (A, B, -A, B, CX, CY - z * S)
def front(x0): return (-A, B, 0, -S, CX + x0 * A, CY + x0 * B)
def side(y0): return (A, B, 0, -S, CX - y0 * A, CY + y0 * B)

def rect(x, y, w, h, r=0):
    if r == 0:
        return [('M', (x, y)), ('L', (x + w, y)), ('L', (x + w, y + h)), ('L', (x, y + h)), ('Z',)]
    k = r * (1 - K); x2 = x + w; y2 = y + h
    return [('M', (x + r, y)), ('L', (x2 - r, y)), ('C', (x2 - k, y), (x2, y + k), (x2, y + r)),
            ('L', (x2, y2 - r)), ('C', (x2, y2 - k), (x2 - k, y2), (x2 - r, y2)),
            ('L', (x + r, y2)), ('C', (x + k, y2), (x, y2 - k), (x, y2 - r)),
            ('L', (x, y + r)), ('C', (x, y + k), (x + k, y), (x + r, y)), ('Z',)]

def circle(cx, cy, r):
    k = r * K
    return [('M', (cx + r, cy)), ('C', (cx + r, cy + k), (cx + k, cy + r), (cx, cy + r)),
            ('C', (cx - k, cy + r), (cx - r, cy + k), (cx - r, cy)),
            ('C', (cx - r, cy - k), (cx - k, cy - r), (cx, cy - r)),
            ('C', (cx + k, cy - r), (cx + r, cy - k), (cx + r, cy)), ('Z',)]

def quad(p0, p1, p2):  # 2차 곡선을 3차로
    c1 = (p0[0] + 2 / 3 * (p1[0] - p0[0]), p0[1] + 2 / 3 * (p1[1] - p0[1]))
    c2 = (p2[0] + 2 / 3 * (p1[0] - p2[0]), p2[1] + 2 / 3 * (p1[1] - p2[1]))
    return ('C', c1, c2, p2)

def bake(segs, m):
    a, b, c, d, e, f = m
    out = []
    for s in segs:
        if s[0] == 'Z': out.append('Z'); continue
        out.append(s[0] + ' '.join('%.2f,%.2f' % (a * x + c * y + e, b * x + d * y + f) for x, y in s[1:]))
    return ' '.join(out)

def pt(x, y, z): return (CX + (x - y) * A, CY + (x + y) * B - z * S)

# (경로, 채움, 투명도, 선색, 선굵기, 그라디언트)
F = []
def add(segs, m, fill=None, alpha=1, stroke=None, sw=0, grad=None):
    F.append(dict(d=bake(segs, m), fill=fill, alpha=alpha, stroke=stroke, sw=sw, grad=grad))

g = floor(0)
add(rect(-70, -2.6, 140, 5.2), g, '#FFFFFF', .28)                                   # 주행선
add(rect(34, -3.6, 6, 7.2, 1.2), g, '#FFFFFF', .55)                                 # 태그
add([('M', (22, 0)), ('L', (42, -15)), quad((42, -15), (49, 0), (42, 15)), ('Z',)], g, '#FFFFFF', .2)  # 센서 범위
add([('M', (33, -8)), quad((33, -8), (37, 0), (33, 8))], g, None, .8, '#FFFFFF', 1.4)
add(rect(-L + 2, -W + 3, 2 * L + 3, 2 * W + 2, 5), g, '#002E80', .4)                # 그림자
g = side(W)
add(rect(-L, Z0, 2 * L, Z1 - Z0), g, '#C6D2E8')
add(rect(-L, Z0, 2 * L, 3.4), g, '#14213A')
g = side(W + 1.5)
add(circle(1, 5.5, 6.2), g, '#14213A')
add(circle(1, 5.5, 2.4), g, '#8EA0C2')
g = front(L)
add(rect(-W, Z0, 2 * W, Z1 - Z0), g, '#A9BAD8')
add(rect(-W, Z0, 2 * W, 3.8), g, '#14213A')
add(rect(-W + 3, Z0 + 1.2, 2 * W - 6, 1.3), g, '#FFC400')
add(rect(-6, 8.6, 12, 3, 1.5), g, '#0B1E3F')
add(circle(0, 10.1, .9), g, '#4FE3FF')
g = floor(Z1)
ty0 = pt(-L, -W, Z1)[1]; ty1 = pt(L, W, Z1)[1]
add(rect(-L, -W, 2 * L, 2 * W), g, grad=(ty0, ty1, '#FFFFFF', '#E3EAF6'))           # 윗면
add(rect(-L + 4, -W + 3.5, 2 * L - 8, 2 * W - 7, 4), g, None, 1, '#BFCCE4', .8)
add(circle(2, 0, 7), g, '#DCE4F2', 1, '#9FB2D4', 1)                                 # 견인 핀
add(circle(2, 0, 2.8), g, '#5F7399')
add(rect(-L + 6, -8, 7, 16, 1.6), g, '#0B1E3F')                                     # 조작 패널
add(rect(-L + 7.8, -6, 3.4, 3, .6), g, '#3EE07A')
add(rect(-L + 7.8, -2, 3.4, 3, .6), g, '#3EE07A')

# 단색(테마 아이콘): 주행선 + 세 면 + 바퀴. 견인 핀은 윗면에 구멍으로.
M = []
M.append((bake(rect(-70, -2.6, 78, 5.2), floor(0)) + ' ' + bake(rect(22, -2.6, 48, 5.2), floor(0)), .45, 'nonZero'))  # 앞면에 비치지 않게 차 밑은 끊는다
M.append((bake(rect(-L, Z0, 2 * L, Z1 - Z0), side(W)), .6, 'nonZero'))
M.append((bake(circle(1, 5.5, 6.2), side(W + 1.5)), .9, 'nonZero'))
M.append((bake(rect(-W, Z0, 2 * W, Z1 - Z0), front(L)), .8, 'nonZero'))
M.append((bake(rect(-L, -W, 2 * L, 2 * W), floor(Z1)) + ' ' + bake(circle(2, 0, 6), floor(Z1)), 1, 'evenOdd'))

HEAD = '<?xml version="1.0" encoding="utf-8"?>\n<!-- %s -->\n<vector xmlns:android="http://schemas.android.com/apk/res/android"\n    xmlns:aapt="http://schemas.android.com/aapt"\n    android:width="108dp"\n    android:height="108dp"\n    android:viewportWidth="108"\n    android:viewportHeight="108">\n'

def a_path(p):
    o = '    <path\n'
    if p['fill']: o += '        android:fillColor="%s"\n' % p['fill']
    if p['alpha'] != 1 and p['fill']: o += '        android:fillAlpha="%s"\n' % p['alpha']
    if p['stroke']:
        o += '        android:strokeColor="%s"\n        android:strokeWidth="%s"\n        android:strokeLineCap="round"\n' % (p['stroke'], p['sw'])
        if p['alpha'] != 1 and not p['fill']: o += '        android:strokeAlpha="%s"\n' % p['alpha']
    if p['grad']:
        y0, y1, c0, c1 = p['grad']
        return o + '        android:pathData="%s">\n        <aapt:attr name="android:fillColor">\n            <gradient android:type="linear" android:startX="54" android:startY="%.2f" android:endX="54" android:endY="%.2f">\n                <item android:offset="0" android:color="%s" />\n                <item android:offset="1" android:color="%s" />\n            </gradient>\n        </aapt:attr>\n    </path>\n' % (p['d'], y0, y1, c0, c1)
    return o + '        android:pathData="%s" />\n' % p['d']

fg = HEAD % '앱 아이콘 전경: 주행선 위의 AGV(등각). 좌표는 미리 계산해 구운 값이다. 안전 영역(가운데 66dp 원) 안에 차체를 둔다.' + ''.join(a_path(p) for p in F) + '</vector>\n'
bg = HEAD % '앱 아이콘 배경: 파랑 그라디언트.' + '''    <path android:pathData="M0,0h108v108h-108z">
        <aapt:attr name="android:fillColor">
            <gradient android:type="linear" android:startX="0" android:startY="0" android:endX="108" android:endY="108">
                <item android:offset="0" android:color="#3A97FF" />
                <item android:offset="1" android:color="#0052CC" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
'''
mono = HEAD % '테마 아이콘(Android 13+)용 단색 레이어. 전경과 같은 모양, 색은 시스템이 입힌다.' + ''.join(
    '    <path\n        android:fillColor="#FFFFFF"\n%s%s        android:pathData="%s" />\n' % (
        '' if al == 1 else '        android:fillAlpha="%s"\n' % al,
        '' if ft == 'nonZero' else '        android:fillType="evenOdd"\n', d) for d, al, ft in M) + '</vector>\n'

def s_path(p, k):
    at = 'd="%s"' % p['d']
    if p['grad']:
        y0, y1, c0, c1 = p['grad']
        return '<linearGradient id="t%s" gradientUnits="userSpaceOnUse" x1="54" y1="%.2f" x2="54" y2="%.2f"><stop offset="0" stop-color="%s"/><stop offset="1" stop-color="%s"/></linearGradient><path %s fill="url(#t%s)"/>' % (k, y0, y1, c0, c1, at, k)
    at += ' fill="%s"' % (p['fill'] or 'none')
    if p['fill'] and p['alpha'] != 1: at += ' fill-opacity="%s"' % p['alpha']
    if p['stroke']:
        at += ' stroke="%s" stroke-width="%s" stroke-linecap="round"' % (p['stroke'], p['sw'])
        if not p['fill'] and p['alpha'] != 1: at += ' stroke-opacity="%s"' % p['alpha']
    return '<path %s/>' % at

def svg_color(k):
    return ('<svg viewBox="18 18 72 72"><linearGradient id="b%s" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#3A97FF"/><stop offset="1" stop-color="#0052CC"/></linearGradient>'
            '<rect width="108" height="108" fill="url(#b%s)"/>%s</svg>') % (k, k, ''.join(s_path(p, k) for p in F))

def svg_mono():
    return '<svg viewBox="18 18 72 72"><rect width="108" height="108" fill="#DCE3F5"/>%s</svg>' % ''.join(
        '<path d="%s" fill="#1F3A7A" fill-opacity="%s" fill-rule="%s"/>' % (d, al, 'evenodd' if ft == 'evenOdd' else 'nonzero') for d, al, ft in M)

html = '''<!doctype html><html lang="ko"><head><meta charset="utf-8"><style>
body{margin:0;width:360px;height:470px;background:linear-gradient(#F8F8FB,#E9E9EF);font-family:'Pretendard','Noto Sans KR','Malgun Gothic',sans-serif;color:#1C1C1E}
h1{margin:0;padding:22px 16px 14px;font-size:18px}
.row{display:flex;justify-content:space-around;padding:0 10px;align-items:flex-end}
.col{text-align:center}.col span{display:block;font-size:12px;color:rgba(60,60,67,.6);font-weight:700;margin-top:10px}
.sq{width:132px;height:132px;border-radius:33px;overflow:hidden;box-shadow:0 10px 22px rgba(20,20,60,.22)}
.ci{width:96px;height:96px;border-radius:48px;overflow:hidden;box-shadow:0 6px 14px rgba(20,20,60,.2)}
.ho{margin:26px auto 0;width:300px;height:112px;border-radius:18px;background:linear-gradient(160deg,#5B7FB8,#2B3F66);display:flex;justify-content:space-around;align-items:center}
.ho div div{width:52px;height:52px;border-radius:15px;overflow:hidden;margin:0 auto}
.ho div.r div{border-radius:26px}
.ho i{display:block;font-style:normal;font-size:12px;color:#fff;margin-top:6px;text-align:center}
svg{display:block;width:100%%;height:100%%}
</style></head><body><h1>아이콘 확정안</h1>
<div class="row"><div class="col"><div class="sq">%s</div><span>둥근 사각</span></div><div class="col"><div class="ci">%s</div><span>원</span></div></div>
<div class="ho"><div><div>%s</div><i>AFT</i></div><div class="r"><div>%s</div><i>AFT</i></div><div><div>%s</div><i>테마</i></div></div>
</body></html>''' % (svg_color(1), svg_color(2), svg_color(3), svg_color(4), svg_mono())

res = pathlib.Path(sys.argv[1]); here = pathlib.Path(__file__).parent
(res / 'drawable' / 'ic_launcher_foreground.xml').write_text(fg, encoding='utf-8', newline='\n')
(res / 'drawable' / 'ic_launcher_background.xml').write_text(bg, encoding='utf-8', newline='\n')
(res / 'drawable' / 'ic_launcher_monochrome.xml').write_text(mono, encoding='utf-8', newline='\n')
(here / 'icon_final.html').write_text(html, encoding='utf-8')
print('ok', len(F), 'paths')
