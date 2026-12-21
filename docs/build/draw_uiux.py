# -*- coding: utf-8 -*-
"""Draw strictly monochrome UI/UX specification figures (no emoji, R=G=B)."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "assets"
OUT.mkdir(parents=True, exist_ok=True)
REG = r"C:\Windows\Fonts\msyh.ttc"
BOLD = r"C:\Windows\Fonts\msyhbd.ttc"
INK, INK2, MUTED, SOFT = "#111111", "#333333", "#666666", "#8C8C8C"
RULE, BG, MIST, WHITE = "#DADADA", "#F7F7F7", "#EFEFEF", "#FFFFFF"
_fonts = {}


def F(size, bold=False):
    k = (size, bold)
    if k not in _fonts:
        _fonts[k] = ImageFont.truetype(BOLD if bold else REG, size)
    return _fonts[k]


class C:
    def __init__(self, w, h, bg=BG):
        self.w, self.h = w, h
        self.im = Image.new("RGB", (w, h), bg)
        self.d = ImageDraw.Draw(self.im)

    def rect(self, box, fill=WHITE, outline=None, width=1, r=0):
        if r:
            self.d.rounded_rectangle(box, radius=r, fill=fill, outline=outline or fill, width=width)
        else:
            self.d.rectangle(box, fill=fill, outline=outline, width=width)

    def line(self, pts, fill=RULE, width=2):
        self.d.line(pts, fill=fill, width=width)

    def dash(self, a, b, fill=MUTED, width=2, dash=12, gap=8):
        x1, y1 = a; x2, y2 = b
        dx, dy = x2 - x1, y2 - y1
        L = (dx * dx + dy * dy) ** 0.5
        if not L:
            return
        ux, uy = dx / L, dy / L
        p = 0
        while p < L:
            e = min(p + dash, L)
            self.line([(x1 + ux * p, y1 + uy * p), (x1 + ux * e, y1 + uy * e)], fill, width)
            p += dash + gap

    def text(self, x, y, txt, size=28, fill=INK, bold=False, anchor="la"):
        self.d.text((x, y), txt, font=F(size, bold), fill=fill, anchor=anchor)

    def tw(self, txt, size=28, bold=False):
        b = self.d.textbbox((0, 0), txt, font=F(size, bold))
        return b[2] - b[0]

    def arrow(self, pts, fill=INK, width=3, head=12, dashed=False):
        if dashed:
            for a, b in zip(pts, pts[1:]):
                self.dash(a, b, fill, width)
        else:
            self.line(pts, fill, width)
        x1, y1 = pts[-2]; x2, y2 = pts[-1]
        dx, dy = x2 - x1, y2 - y1
        L = (dx * dx + dy * dy) ** 0.5 or 1
        ux, uy = dx / L, dy / L
        px, py = -uy, ux
        bx, by = x2 - ux * head, y2 - uy * head
        self.d.polygon([(x2, y2), (bx + px * head * .55, by + py * head * .55),
                        (bx - px * head * .55, by - py * head * .55)], fill=fill)

    def wrap(self, txt, size, maxw, bold=False):
        lines = []
        closing = "，。；：、！？）》”’）】"
        opening = "（《“‘（【"
        for para in txt.split("\n"):
            cur = ""
            for ch in para:
                if cur and self.tw(cur + ch, size, bold) > maxw:
                    if ch in closing:
                        lines.append(cur + ch)
                        cur = ""
                    elif cur[-1] in opening:
                        lines.append(cur[:-1])
                        cur = cur[-1] + ch
                    else:
                        lines.append(cur)
                        cur = ch
                else:
                    cur += ch
            lines.append(cur)
        return lines

    def para(self, x, y, txt, size=28, maxw=400, fill=INK, bold=False, lh=None):
        lh = lh or int(size * 1.55)
        for ln in self.wrap(txt, size, maxw, bold):
            self.text(x, y, ln, size, fill, bold)
            y += lh
        return y

    def tag(self, x, y, label, variant="outline", size=24, h=40, pad=13):
        w = self.tw(label, size, variant in ("strong", "inverse")) + 2 * pad
        if variant == "inverse":
            self.rect((x, y, x + w, y + h), INK, INK, 1, 2)
            self.text(x + pad, y + (h - size) // 2 - 2, label, size, WHITE, True)
        elif variant == "strong":
            self.rect((x, y, x + w, y + h), WHITE, INK, 2, 2)
            self.text(x + pad, y + (h - size) // 2 - 2, label, size, INK, True)
        elif variant == "muted":
            self.rect((x, y, x + w, y + h), MIST, RULE, 1, 2)
            self.text(x + pad, y + (h - size) // 2 - 2, label, size, MUTED, False)
        else:
            self.rect((x, y, x + w, y + h), WHITE, MUTED, 1, 2)
            self.text(x + pad, y + (h - size) // 2 - 2, label, size, INK, False)
        return w

    def button(self, box, label, variant="primary", size=28, r=3):
        x1, y1, x2, y2 = box
        if variant == "primary":
            self.rect(box, INK, INK, 1, r); self.text((x1 + x2) // 2, (y1 + y2) // 2 - 1, label, size, WHITE, True, "mm")
        elif variant == "disabled":
            self.rect(box, MIST, RULE, 1, r); self.text((x1 + x2) // 2, (y1 + y2) // 2 - 1, label, size, SOFT, False, "mm")
        else:
            self.rect(box, WHITE, INK, 1, r); self.text((x1 + x2) // 2, (y1 + y2) // 2 - 1, label, size, INK, True, "mm")

    def label(self, x, y, tag, title, sub=None, tw=1800):
        self.text(x, y, tag, 23, MUTED, True)
        self.text(x, y + 32, title, 46, INK, True)
        if sub:
            self.text(x, y + 96, sub, 27, MUTED)

    def save(self, name):
        self.im.save(OUT / name, "PNG", optimize=True)
        print("saved", name, self.im.size)


def foundations():
    c = C(1800, 1100, WHITE)
    c.label(70, 44, "VISUAL FOUNDATIONS  /  01", "纸墨秩序：只用灰阶建立清晰层级")
    # Left: palette
    c.rect((70, 190, 810, 1030), BG, RULE, 1, 14)
    c.text(100, 218, "色彩与对比", 34, INK, True)
    c.text(100, 266, "所有颜色均为中性灰；状态由文字、边框和字重表达。", 25, MUTED)
    sw = [("#111111", "主墨 Ink 900", "正文 / 标题 / 主按钮"), ("#333333", "次墨 Ink 700", "悬停 / 强调文字"),
          ("#666666", "次文 Ink 500", "说明 / 元信息"), ("#767676", "控件边 Control", "输入框 / 次按钮描边"),
          ("#8C8C8C", "禁用文字 Muted", "仅用于非关键禁用项"), ("#DADADA", "分隔线 Rule", "表格 / 卡片外框"),
          ("#EFEFEF", "浅底 Fog", "禁用底 / 表头"), ("#FFFFFF", "纸白 Paper", "页面 / 卡片底")]
    for i, (hexv, nm, use) in enumerate(sw):
        col, row = i % 2, i // 2
        x = 100 + col * 346; y = 318 + row * 168
        c.rect((x, y, x + 322, y + 146), WHITE, RULE, 1, 8)
        c.rect((x + 12, y + 12, x + 116, y + 134), hexv, RULE if hexv == WHITE else hexv, 1, 5)
        c.text(x + 132, y + 18, hexv, 27, INK, True)
        c.text(x + 132, y + 58, nm, 22, INK2, True)
        c.text(x + 132, y + 94, use, 20, MUTED)
    # Right top: type
    c.rect((840, 190, 1730, 600), BG, RULE, 1, 14)
    c.text(872, 218, "字阶与节奏", 34, INK, True)
    c.text(872, 268, "一套中文无衬线字体；用字号、字重与留白区分信息。", 25, MUTED)
    c.text(872, 338, "服务有时长，善意有回响。", 50, INK, True)
    c.text(1640, 360, "H1 / 40", 22, MUTED)
    c.line([(872, 418), (1698, 418)], RULE, 1)
    c.text(872, 444, "活动详情与报名确认", 36, INK, True); c.text(1640, 456, "H2 / 28", 22, MUTED)
    c.text(872, 504, "正文 15–16 px，行高 1.55。", 26, INK2, True)
    c.text(872, 546, "说明文字 13–14 px，颜色不低于 #666666。", 26, INK2, True)
    # Right bottom: components
    c.rect((840, 630, 1730, 1030), BG, RULE, 1, 14)
    c.text(872, 658, "组件气质", 34, INK, True)
    c.text(872, 706, "小圆角、直角胶囊不入场；无渐变、无装饰投影。", 25, MUTED)
    c.button((872, 780, 1072, 850), "确认报名", "primary", 27)
    c.button((1090, 780, 1270, 850), "取消", "secondary", 27)
    c.button((1288, 780, 1498, 850), "处理中", "disabled", 27)
    c.text(1530, 802, "文字链接", 27, INK, True); c.line([(1530, 836), (1640, 836)], INK, 2)
    c.tag(872, 900, "报名中", "strong"); c.tag(1000, 900, "已完成", "outline"); c.tag(1128, 900, "时长异常", "inverse"); c.tag(1282, 900, "已取消", "muted")
    c.rect((872, 958, 1650, 1008), WHITE, MUTED, 1, 20); c.text(896, 968, "搜索活动名称或地点", 25, SOFT)
    c.save("ux-foundations.png")


def ia():
    c = C(1800, 1120, BG)
    c.label(70, 44, "INFORMATION ARCHITECTURE  /  02", "两个工作区，一套任务语言")
    # volunteer lane
    c.rect((70, 188, 1090, 1000), WHITE, RULE, 1, 14)
    c.text(100, 212, "志愿者工作区", 33, INK, True); c.text(100, 256, "移动优先，桌面兼容；围绕“找活动—参加—看记录”组织。", 24, MUTED)
    c.rect((100, 310, 580, 380), INK, INK, 1, 8); c.text(122, 328, "益起来 · 志愿服务", 32, WHITE, True)
    c.line([(340, 380), (340, 416)], INK, 2); c.line([(169, 416), (1029, 416)], INK, 2)
    cols = [("首页", ["下一场服务", "累计服务时长", "常用入口"]), ("活动", ["搜索与筛选", "活动详情", "报名确认"]),
            ("助手", ["查询与解释", "结构化结果", "待确认卡片"]), ("服务", ["我的报名", "服务记录", "时长证明"]), ("我的", ["个人资料", "账号与安全", "切换工作区"])]
    for i, (name, items) in enumerate(cols):
        x = 100 + i * 190; w = 170
        cx = x + w // 2
        c.line([(cx, 416), (cx, 448)], INK, 2)
        c.rect((x, 448, x + w, 510), BG, RULE, 1, 6); c.text(cx, 461, name, 30, INK, True, "ma")
        c.line([(cx, 510), (cx, 542)], RULE, 2)
        for j, item in enumerate(items):
            y = 552 + j * 88
            c.rect((x, y, x + w, y + 66), WHITE, RULE, 1, 5); c.text(cx, y + 16, item, 24, INK2, anchor="ma")
    c.rect((100, 890, 1060, 978), MIST, None, 0, 6)
    c.para(122, 902, "边界：助手只在个人志愿者工作区出现；组织者或管理员处理名单、审核和更正时，使用确定性页面。", 24, 910, INK2, lh=35)
    # management lane
    c.rect((1120, 188, 1730, 1000), WHITE, RULE, 1, 14)
    c.text(1150, 212, "组织者 / 管理员工作区", 33, INK, True); c.text(1150, 256, "桌面优先；按角色与数据范围显示。", 24, MUTED)
    c.rect((1150, 310, 1700, 380), INK, INK, 1, 8); c.text(1172, 328, "管理工作台", 32, WHITE, True)
    rows = [("工作台", "组织者 · 管理员"), ("活动管理", "仅本人创建 · 全部"), ("报名与出勤", "所负责活动 · 全部"),
            ("志愿者档案", "管理员"), ("时长更正", "管理员"), ("证明审核", "管理员"), ("审计日志", "本人 · 全部")]
    c.line([(1300, 380), (1300, 408)], INK, 2)
    for i, (name, scope) in enumerate(rows):
        y = 418 + i * 76
        c.rect((1200, y, 1650, y + 60), BG if i % 2 == 0 else WHITE, RULE, 1, 5)
        c.text(1220, y + 13, name, 28, INK, True)
        c.text(1628, y + 17, scope, 22, MUTED, anchor="ra")
    # bottom base band
    c.rect((70, 1030, 1730, 1088), INK, INK, 1, 4)
    c.text(900, 1045, "共享底座   认证会话  ·  RBAC 与数据范围  ·  实时业务服务  ·  操作留痕", 27, WHITE, True, "ma")
    c.save("ux-ia.png")


def phone(c, x, y, title):
    c.rect((x, y, x + 460, y + 1010), WHITE, INK, 3, 36)
    # soft top status area marks, deliberately no emoji/iconography
    c.text(x + 32, y + 28, title, 24, MUTED, True)
    c.line([(x + 28, y + 70), (x + 432, y + 70)], RULE, 1)


def mobile():
    c = C(1800, 1215, BG)
    c.label(70, 42, "MOBILE WIREFRAMES  /  03", "志愿者端：看清下一步，再完成办理", "390 px 基准宽度的低保真线框；仅表达信息层级、主要控件与状态，不替代高保真稿。")
    # Phone A
    x, y = 70, 190
    phone(c, x, y, "A  /  首页 · 服务总览")
    c.text(x + 32, y + 88, "益起来", 36, INK, True); c.d.ellipse((x + 380, y + 84, x + 430, y + 134), fill=INK); c.text(x + 405, y + 109, "林", 25, WHITE, True, "mm")
    c.text(x + 32, y + 154, "下午好，林晓", 40, INK, True); c.text(x + 32, y + 210, "12月21日 周一 · 上海", 24, MUTED)
    c.text(x + 32, y + 270, "下一场服务", 29, INK, True)
    c.rect((x + 32, y + 318, x + 428, y + 552), WHITE, INK, 2, 12)
    c.text(x + 54, y + 338, "河畔清洁志愿行动", 31, INK, True); c.tag(x + 316, y + 336, "已报名", "strong", 22, 36, 10)
    c.text(x + 54, y + 394, "12月26日 周六  09:00–11:30", 25, INK2); c.text(x + 54, y + 437, "河畔社区广场", 25, MUTED)
    c.text(x + 54, y + 493, "签到开放：08:45–09:30", 24, MUTED)
    c.button((x + 32, y + 584, x + 428, y + 652), "查看报名详情", "primary", 28)
    c.text(x + 32, y + 708, "累计服务时长", 28, INK, True); c.text(x + 32, y + 754, "42 小时 30 分钟", 44, INK, True); c.text(x + 32, y + 818, "以有效服务记录为准", 24, MUTED)
    c.line([(x + 32, y + 870), (x + 428, y + 870)], RULE, 1)
    for i, lab in enumerate(["我的报名", "服务记录", "时长证明"]):
        c.text(x + 32 + i * 138, y + 878, lab, 25, INK, True)
    c.line([(x + 28, y + 930), (x + 432, y + 930)], RULE, 1)
    for i, lab in enumerate(["首页", "活动", "助手", "服务", "我的"]):
        cx = x + 49 + i * 91
        c.text(cx, y + 950, lab, 25, INK if i == 0 else MUTED, i == 0, "ma")
        if i == 0:
            c.line([(cx, y + 942), (cx + 50, y + 942)], INK, 3)
    # Phone B
    x, y = 670, 190
    phone(c, x, y, "B  /  活动详情 · 可报名")
    c.text(x + 32, y + 88, "返回", 27, INK, True); c.text(x + 230, y + 88, "活动详情", 29, INK, True, "ma")
    c.text(x + 32, y + 160, "河畔清洁志愿行动", 38, INK, True)
    c.tag(x + 32, y + 222, "环境保护", "outline", 23, 38, 11); c.tag(x + 156, y + 222, "报名中", "strong", 23, 38, 11)
    c.line([(x + 32, y + 286), (x + 428, y + 286)], RULE, 1)
    facts = [("时间", "12月26日 周六  09:00–11:30"), ("地点", "河畔社区广场"), ("名额", "剩余 8 / 30 个名额")]
    for i, (k, v) in enumerate(facts):
        yy = y + 310 + i * 58
        c.text(x + 32, yy, k, 25, MUTED); c.text(x + 114, yy, v, 26, INK, i == 2)
    c.line([(x + 32, y + 494), (x + 428, y + 494)], RULE, 1)
    c.text(x + 32, y + 524, "活动内容", 30, INK, True)
    c.para(x + 32, y + 580, "清理河岸步道垃圾，开展分类记录。现场提供手套与工具，请穿轻便鞋。", 25, 392, INK2, lh=41)
    c.text(x + 32, y + 752, "报名与退出", 30, INK, True)
    c.text(x + 32, y + 806, "报名截止  12月24日 18:00", 25, INK2)
    c.para(x + 32, y + 854, "报名截止前且未签到可退出；退出后名额释放，不可再次报名该活动。", 24, 394, MUTED, lh=38)
    c.line([(x + 28, y + 952), (x + 432, y + 952)], RULE, 1)
    c.text(x + 230, y + 966, "报名成功后占用 1 个名额", 23, MUTED, False, "ma")
    c.button((x + 32, y + 1000 - 68, x + 428, y + 1000 - 8), "立即报名", "primary", 29)
    # Phone C
    x, y = 1270, 190
    phone(c, x, y, "C  /  志愿服务助手 · 待确认")
    c.text(x + 32, y + 88, "志愿服务助手", 31, INK, True); c.text(x + 32, y + 136, "仅处理你的志愿服务事项", 24, MUTED); c.line([(x + 28, y + 182), (x + 432, y + 182)], RULE, 1)
    c.rect((x + 206, y + 208, x + 428, y + 302), INK, INK, 1, 16)
    c.text(x + 224, y + 222, "帮我报名周六的", 26, WHITE); c.text(x + 224, y + 260, "河畔清洁行动", 26, WHITE)
    c.para(x + 32, y + 336, "找到了这场活动。确认后才会为你报名。", 28, 390, INK, lh=44)
    c.rect((x + 32, y + 430, x + 428, y + 560), BG, RULE, 1, 10)
    c.text(x + 50, y + 444, "河畔清洁志愿行动", 29, INK, True); c.text(x + 50, y + 488, "12月26日 09:00–11:30", 25, INK2); c.text(x + 50, y + 524, "河畔社区广场  ·  剩余 8", 24, MUTED)
    c.rect((x + 32, y + 588, x + 428, y + 922), WHITE, INK, 2, 12)
    c.text(x + 52, y + 606, "待确认 · 报名活动", 29, INK, True)
    for i, (k, v) in enumerate([("活动", "河畔清洁志愿行动"), ("时间", "12月26日 09:00–11:30"), ("地点", "河畔社区广场")]):
        yy = y + 660 + i * 42
        c.text(x + 52, yy, k, 25, MUTED); c.text(x + 128, yy, v, 25, INK, i == 0)
    c.text(x + 52, y + 796, "尚未报名，确认后占用 1 个名额。", 24, INK2)
    c.text(x + 52, y + 832, "有效期还剩 9 分 42 秒", 23, MUTED)
    c.button((x + 52, y + 870 - 2, x + 244, y + 920 - 2), "取消", "secondary", 26); c.button((x + 258, y + 870 - 2, x + 408, y + 920 - 2), "确认报名", "primary", 26)
    c.line([(x + 28, y + 946), (x + 432, y + 946)], RULE, 1)
    c.rect((x + 32, y + 960, x + 428, y + 1012), WHITE, MUTED, 1, 24); c.text(x + 52, y + 971, "描述想办理的事项", 24, SOFT); c.rect((x + 350, y + 965, x + 420, y + 1007), INK, INK, 1, 18); c.text(x + 385, y + 986, "发送", 23, WHITE, True, "mm")
    c.save("ux-mobile.png")


def admin():
    c = C(1800, 1130, BG)
    c.label(70, 42, "DESKTOP WIREFRAME  /  04", "管理工作台：在同一张表里看清名额、状态与下一步", "1440 px 基准宽度；此图为管理员视角。组织者仅看到本人负责的活动与获批的数据范围。")
    x0, y0, x1, y1 = 70, 190, 1730, 1100
    c.rect((x0, y0, x1, y1), WHITE, RULE, 1, 10)
    # Sidebar
    c.rect((x0, y0, x0 + 270, y1), BG, RULE, 1, 10); c.line([(x0 + 270, y0), (x0 + 270, y1)], RULE, 1)
    c.text(x0 + 30, y0 + 30, "益起来", 36, INK, True); c.text(x0 + 30, y0 + 84, "管理工作区", 25, MUTED)
    menu = [("工作台", False), ("活动管理", True), ("报名与出勤", False), ("志愿者档案", False), ("时长更正", False), ("证明审核", False), ("审计日志", False)]
    for i, (name, act) in enumerate(menu):
        yy = y0 + 156 + i * 70
        if act:
            c.rect((x0 + 18, yy, x0 + 252, yy + 52), INK, INK, 1, 5); c.text(x0 + 38, yy + 11, name, 27, WHITE, True)
        else:
            c.text(x0 + 38, yy + 11, name, 27, INK2)
    c.line([(x0 + 28, y1 - 118), (x0 + 242, y1 - 118)], RULE, 1); c.text(x0 + 30, y1 - 94, "返回个人志愿服务", 25, INK, True); c.text(x0 + 30, y1 - 52, "当前角色：管理员", 22, MUTED)
    # Topbar & page heading
    px = x0 + 270
    c.line([(px, y0 + 72), (x1, y0 + 72)], RULE, 1); c.text(px + 44, y0 + 24, "管理工作区  /  活动管理", 25, MUTED)
    c.d.ellipse((x1 - 78, y0 + 16, x1 - 36, y0 + 58), fill=INK); c.text(x1 - 57, y0 + 37, "陈", 22, WHITE, True, "mm"); c.text(x1 - 98, y0 + 23, "管理员", 25, INK, anchor="ra")
    c.text(px + 44, y0 + 104, "活动管理", 46, INK, True); c.text(px + 44, y0 + 170, "创建、发布与取消活动；名额与状态实时来自业务服务。", 26, MUTED)
    c.button((x1 - 230, y0 + 114, x1 - 44, y0 + 174), "新建活动", "primary", 27)
    # Tabs
    tabs = [("全部  12", True), ("报名中  5", False), ("待开始  3", False), ("已结束  4", False)]
    tx = px + 44
    for lab, act in tabs:
        c.text(tx, y0 + 242, lab, 28, INK if act else MUTED, act)
        if act:
            c.line([(tx, y0 + 286), (tx + c.tw(lab, 28, True), y0 + 286)], INK, 4)
        tx += c.tw(lab, 28, True) + 62
    c.line([(px + 44, y0 + 288), (x1 - 44, y0 + 288)], RULE, 1)
    # Filters
    fy = y0 + 316
    c.rect((px + 44, fy, px + 474, fy + 56), WHITE, MUTED, 1, 3); c.text(px + 64, fy + 11, "搜索活动名称", 26, SOFT)
    c.rect((px + 494, fy, px + 704, fy + 56), WHITE, MUTED, 1, 3); c.text(px + 514, fy + 11, "全部状态", 26, INK2); c.text(px + 668, fy + 8, "v", 24, MUTED)
    c.rect((px + 724, fy, px + 934, fy + 56), WHITE, MUTED, 1, 3); c.text(px + 744, fy + 11, "全部时间", 26, INK2); c.text(px + 898, fy + 8, "v", 24, MUTED)
    c.text(px + 962, fy + 11, "重置筛选", 26, INK, True)
    # Table
    tx = px + 44; ty = fy + 92; right = x1 - 44; hh = 56
    c.rect((tx, ty, right, ty + hh), MIST, None, 0, 0)
    cols = [tx + 24, tx + 444, tx + 680, tx + 850, tx + 1028]
    for xx, lab in zip(cols, ["活动", "服务时间", "已确认报名", "名额", "状态"]):
        c.text(xx, ty + 14, lab, 25, INK, True)
    c.text(right - 24, ty + 14, "操作", 25, INK, True, "ra")
    rows = [("河畔清洁志愿行动", "ID 1024 · 环境保护", "12月26日", "09:00–11:30", "24 人", "24 / 30", 0.80, "报名中", "strong"),
            ("社区书屋整理", "ID 1025 · 文化教育", "12月24日", "14:00–16:00", "12 人", "12 / 12", 1.0, "已报满", "inverse"),
            ("长者手机课堂", "ID 1026 · 助老服务", "12月22日", "09:30–11:00", "6 人", "6 / 10", 0.6, "报名已截止", "outline"),
            ("冬日入户探访", "ID 1018 · 助老服务", "12月20日", "09:00–11:00", "15 人", "15 / 15", 1.0, "已结束", "muted")]
    row_h = 90
    for i, (title, sub, d, tm, booked, cap, ratio, stat, var) in enumerate(rows):
        yy = ty + hh + i * row_h; c.line([(tx, yy), (right, yy)], RULE, 1)
        c.text(cols[0], yy + 11, title, 29, INK, True); c.text(cols[0], yy + 52, sub, 22, MUTED)
        c.text(cols[1], yy + 12, d, 26, INK2); c.text(cols[1], yy + 50, tm, 23, MUTED)
        c.text(cols[2], yy + 27, booked, 26, INK2)
        c.text(cols[3], yy + 8, cap, 27, INK, True)
        c.rect((cols[3], yy + 50, cols[3] + 120, yy + 56), MIST, None, 0, 3); c.rect((cols[3], yy + 50, cols[3] + int(120 * ratio), yy + 56), INK, None, 0, 3)
        c.tag(cols[4], yy + 24, stat, var, 23, 38, 12)
        c.text(right - 24, yy + 27, "查看", 26, INK, True, "ra")
    end_y = ty + hh + 4 * row_h
    c.line([(tx, end_y), (right, end_y)], RULE, 1)
    # pagination
    py = end_y + 26
    c.text(tx + 24, py, "共 12 条  ·  每页 10 条", 24, MUTED)
    c.text(right - 24, py, "上一页    1    2    下一页", 25, INK, True, "ra")
    c.save("ux-admin.png")


def ai_flow():
    c = C(1800, 1180, BG)
    c.label(70, 42, "AI EXPERIENCE  /  05", "两阶段确认：模型负责准备，用户负责决定，服务端负责事实")
    def box(x, y, w, title, sub, dark=False, h=148):
        c.rect((x, y, x + w, y + h), INK if dark else WHITE, INK if dark else INK, 2, 12)
        c.text(x + 24, y + 20, title, 30, WHITE if dark else INK, True)
        c.para(x + 24, y + 72, sub, 24, w - 48, WHITE if dark else MUTED, lh=36)
    xs = [70, 490, 910, 1330]; w = 400
    box(xs[0], 190, w, "1  用户表达需求", "“帮我报名周六的河畔清洁行动。”")
    box(xs[1], 190, w, "2  模型选择写工具", "只准备待确认动作；不写报名、出勤或时长表。")
    box(xs[2], 190, w, "3  校验并保存 PENDING", "服务端生成 actionKey、可信摘要与 expiresAt。")
    box(xs[3], 190, w, "4  前端渲染确认卡片", "只展示结构化 pendingActions；不从文本解析成功。")
    for i in range(3):
        c.arrow([(xs[i] + w + 3, 264), (xs[i + 1] - 4, 264)], INK, 3, 13)
    c.arrow([(xs[3] + w // 2, 340), (xs[3] + w // 2, 448)], INK, 3, 13)
    box(xs[3], 452, w, "5  用户显式点击确认", "按钮进入处理中并防连点；请求带 actionKey。")
    box(xs[2], 452, w, "6  后端锁行并重校验", "不调用模型；以确认时的名额、窗口、状态为准。")
    box(xs[1], 452, w, "7  原子提交或记录业务拒绝", "写入业务、结果与动作终态；任一步失败整体回滚。")
    box(xs[0], 452, w, "8  展示确定性结果", "成功显示结果摘要；失败显示原因与下一步。", True)
    c.arrow([(xs[3] - 4, 526), (xs[2] + w + 4, 526)], INK, 3, 13)
    c.arrow([(xs[2] - 4, 526), (xs[1] + w + 4, 526)], INK, 3, 13)
    c.arrow([(xs[1] - 4, 526), (xs[0] + w + 4, 526)], INK, 3, 13)
    # terminal states
    c.text(70, 672, "动作终态  /  以服务端状态为准", 30, INK, True)
    states = [("CONFIRMED", "提交成功", "显示执行结果；重复确认重放同一结果，不重复写入。"),
              ("FAILED", "确认时业务拒绝", "显示真实原因；本动作不可再确认，重新发起需新动作。"),
              ("EXPIRED", "有效期已过", "未执行任何业务写入；卡片只保留“重新发起”。"),
              ("CANCELLED", "用户主动取消", "仅 PENDING 可取消；不产生业务副作用。")]
    for i, (en, zh, desc) in enumerate(states):
        x = xs[i]; y = 724
        c.rect((x, y, x + w, y + 230), WHITE, RULE, 1, 10)
        c.rect((x, y, x + w, y + 10), INK, INK, 0, 0)
        c.text(x + 24, y + 32, en, 29, INK, True); c.text(x + 24, y + 78, zh, 27, MUTED, True)
        c.para(x + 24, y + 128, desc, 24, w - 48, INK2, lh=38)
    # edge notes
    c.rect((70, 1004, 1730, 1114), INK, INK, 1, 10)
    c.text(100, 1024, "不可越过的边界", 28, WHITE, True)
    c.text(100, 1068, "模型只准备动作，不能确认；只有用户显式点击且后端重校验通过，才产生业务写入。终态不回 PENDING；重试确认使用同一 actionKey。", 26, WHITE)
    c.save("ux-ai-flow.png")


def ai_states():
    c = C(1800, 1045, BG)
    c.label(70, 42, "PENDING ACTION CARD  /  06", "同一张动作卡，如实呈现五个阶段", "卡片只读取服务端结构化字段；下方状态样式为设计规范示意。")
    xs = [70 + i * 425 for i in range(4)]; w = 390; top = 190
    for x in xs:
        c.rect((x, top, x + w, top + 780), WHITE, RULE, 1, 12)

    def heading(x, code, title, variant, stripe=False):
        if stripe:
            c.rect((x, top, x + w, top + 780), WHITE, INK, 2, 12)
            c.rect((x + 2, top + 2, x + w - 2, top + 12), INK, INK, 0, 0)
        c.tag(x + 24, top + 24, code, variant, 20, 32, 9)
        c.text(x + 24, top + 66, title, 30, INK, True)
        c.line([(x + 24, top + 118), (x + w - 24, top + 118)], RULE, 1)

    def rows(x, data):
        for i, (key, value) in enumerate(data):
            yy = top + 138 + i * 44
            c.text(x + 24, yy, key, 22, MUTED)
            c.text(x + 110, yy, value, 22, INK)

    # PENDING
    x = xs[0]; heading(x, "PENDING", "待确认 · 报名活动", "outline")
    rows(x, [("活动", "河畔清洁志愿行动"), ("时间", "12月26日 09:00–11:30"), ("地点", "河畔社区广场")])
    c.line([(x + 24, top + 280), (x + w - 24, top + 280)], RULE, 1)
    c.para(x + 24, top + 300, "尚未报名，确认后占用 1 个名额。", 24, 340, INK2, lh=39)
    c.text(x + 24, top + 394, "有效期还剩 09:42", 24, MUTED)
    c.button((x + 24, top + 588, x + 148, top + 652), "取消", "secondary", 25)
    c.button((x + 162, top + 588, x + w - 24, top + 652), "确认报名", "primary", 25)
    c.para(x + 24, top + 682, "风险与后果写在按钮上方，不藏在帮助文档里。", 23, 340, MUTED, lh=36)

    # CONFIRMING (local UI state)
    x = xs[1]; heading(x, "确认中", "正在处理 · 报名活动", "strong")
    rows(x, [("活动", "河畔清洁志愿行动"), ("时间", "12月26日 09:00–11:30"), ("地点", "河畔社区广场")])
    c.line([(x + 24, top + 280), (x + w - 24, top + 280)], RULE, 1)
    c.para(x + 24, top + 300, "正在向服务端确认，并重新校验名额与时间窗口，请稍候。", 24, 340, INK2, lh=39)
    c.button((x + 24, top + 588, x + w - 24, top + 652), "处理中", "disabled", 25)
    c.para(x + 24, top + 682, "处理中禁用按钮；网络未知时以同一 actionKey 重试。", 23, 340, MUTED, lh=36)

    # CONFIRMED
    x = xs[2]; heading(x, "CONFIRMED", "已完成 · 报名成功", "outline", True)
    rows(x, [("活动", "河畔清洁志愿行动"), ("状态", "已报名"), ("时间", "12月21日 14:02")])
    c.line([(x + 24, top + 280), (x + w - 24, top + 280)], RULE, 1)
    c.para(x + 24, top + 300, "名额已保留。报名截止前且未签到可退出；退出后释放名额，不可再次报名该活动。", 24, 340, INK2, lh=39)
    c.button((x + 24, top + 588, x + w - 24, top + 652), "查看我的报名", "secondary", 25)
    c.para(x + 24, top + 682, "成功后保留结果与入口；重放同一动作只返回同一结果。", 23, 340, MUTED, lh=36)

    # FAILED
    x = xs[3]; heading(x, "FAILED", "未完成 · 名额已满", "inverse")
    rows(x, [("活动", "河畔清洁志愿行动"), ("原因", "名额刚刚用完"), ("结果", "未生成有效报名")])
    c.line([(x + 24, top + 280), (x + w - 24, top + 280)], RULE, 1)
    c.para(x + 24, top + 300, "本次未占用名额，也未产生有效报名。可刷新查看最新名额，或改报其他活动。", 24, 340, INK2, lh=39)
    c.button((x + 24, top + 516, x + w - 24, top + 580), "刷新活动", "secondary", 25)
    c.rect((x + 24, top + 608, x + w - 24, top + 764), BG, RULE, 1, 8)
    c.text(x + 42, top + 624, "EXPIRED · 确认已过期", 24, INK, True)
    c.para(x + 42, top + 668, "未执行报名，未占用名额。\n操作：重新发起新动作。", 22, 306, INK2, lh=36)
    c.save("ux-ai-states.png")


if __name__ == "__main__":
    foundations(); ia(); mobile(); admin(); ai_flow(); ai_states()
