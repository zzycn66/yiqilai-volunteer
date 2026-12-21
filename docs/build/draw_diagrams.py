# -*- coding: utf-8 -*-
"""Generate clean PNG diagrams for the Yiqilai development document."""
from pathlib import Path
from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
OUT = ROOT / "assets"
OUT.mkdir(parents=True, exist_ok=True)
S = 2
FONT_REG = r"C:\Windows\Fonts\msyh.ttc"
FONT_BOLD = r"C:\Windows\Fonts\msyhbd.ttc"

C = {
    "bg": "#F7FAF9", "ink": "#172B2A", "muted": "#526766", "line": "#D6E2E0",
    "teal": "#0F766E", "teal_dark": "#0B4F4A", "teal_light": "#E1F3EF",
    "amber": "#B45309", "amber_light": "#FFF4D6", "blue": "#1D4ED8",
    "blue_light": "#E7EFFF", "purple": "#6D28D9", "purple_light": "#F1EAFE",
    "white": "#FFFFFF", "rose": "#BE123C", "rose_light": "#FFE8EE",
    "slate": "#334155", "slate_light": "#EEF2F6",
}
_fonts = {}


def font(size, bold=False):
    key = (size, bold)
    if key not in _fonts:
        _fonts[key] = ImageFont.truetype(FONT_BOLD if bold else FONT_REG, int(size * S))
    return _fonts[key]


def sc(v):
    return int(round(v * S))


class Canvas:
    def __init__(self, w, h, bg=C["bg"]):
        self.w, self.h = w, h
        self.im = Image.new("RGB", (sc(w), sc(h)), bg)
        self.d = ImageDraw.Draw(self.im)

    def rr(self, box, fill, outline=None, radius=22, width=2):
        x1, y1, x2, y2 = box
        self.d.rounded_rectangle((sc(x1), sc(y1), sc(x2), sc(y2)), radius=sc(radius),
                                 fill=fill, outline=outline or fill, width=sc(width))

    def text(self, xy, txt, size=28, fill=C["ink"], bold=False, anchor="la", spacing=8):
        self.d.multiline_text((sc(xy[0]), sc(xy[1])), txt, font=font(size, bold), fill=fill,
                              anchor=anchor, spacing=sc(spacing), align="center" if anchor in ("ma", "mm") else "left")

    def line(self, pts, fill=C["line"], width=3):
        self.d.line([(sc(x), sc(y)) for x, y in pts], fill=fill, width=sc(width), joint="curve")

    def dashed(self, a, b, fill=C["muted"], width=3, dash=14, gap=10):
        x1, y1 = a
        x2, y2 = b
        dx, dy = x2 - x1, y2 - y1
        length = (dx * dx + dy * dy) ** 0.5
        if length == 0:
            return
        ux, uy = dx / length, dy / length
        pos = 0
        while pos < length:
            end = min(pos + dash, length)
            self.line([(x1 + ux * pos, y1 + uy * pos), (x1 + ux * end, y1 + uy * end)], fill=fill, width=width)
            pos += dash + gap

    def arrow(self, pts, fill=C["teal"], width=5, head=16, dashed=False):
        if dashed:
            for i in range(len(pts) - 1):
                self.dashed(pts[i], pts[i + 1], fill=fill, width=width, dash=12, gap=8)
        else:
            self.line(pts, fill=fill, width=width)
        (x1, y1), (x2, y2) = pts[-2], pts[-1]
        dx, dy = x2 - x1, y2 - y1
        length = (dx * dx + dy * dy) ** 0.5 or 1
        ux, uy = dx / length, dy / length
        px, py = -uy, ux
        bx, by = x2 - ux * head, y2 - uy * head
        tri = [(sc(x2), sc(y2)), (sc(bx + px * head * 0.55), sc(by + py * head * 0.55)),
               (sc(bx - px * head * 0.55), sc(by - py * head * 0.55))]
        self.d.polygon(tri, fill=fill)

    def pill(self, xy, txt, size=22, fill=C["white"], color=C["muted"], bold=False, padx=16, pady=7):
        x, y = xy
        f = font(size, bold)
        bbox = self.d.textbbox((0, 0), txt, font=f)
        w = (bbox[2] - bbox[0]) / S + 2 * padx
        h = (bbox[3] - bbox[1]) / S + 2 * pady
        self.rr((x, y, x + w, y + h), fill=fill, radius=h / 2)
        self.text((x + w / 2, y + h / 2 - 1), txt, size=size, fill=color, bold=bold, anchor="mm")
        return w

    def save(self, name):
        final = self.im.resize((self.w, self.h), Image.Resampling.LANCZOS)
        path = OUT / name
        final.save(path, "PNG", optimize=True)
        print("saved", path, final.size)


def card(c, box, title, lines=(), fill=C["white"], border=C["line"], title_color=C["ink"],
         title_size=30, line_size=24, accent=None, radius=22):
    c.rr(box, fill=fill, outline=border, radius=radius, width=2)
    x1, y1, x2, y2 = box
    if accent:
        c.rr((x1, y1 + 20, x1 + 8, y2 - 20), fill=accent, radius=4)
        x1 += 28
    c.text((x1 + 25, y1 + 22), title, size=title_size, fill=title_color, bold=True)
    yy = y1 + 22 + title_size + 18
    for ln in lines:
        c.text((x1 + 25, yy), ln, size=line_size, fill=C["muted"])
        yy += line_size + 10


def architecture():
    c = Canvas(1800, 1140)
    # Access layer
    c.text((80, 48), "访问入口", size=25, bold=True, fill=C["teal_dark"])
    entry = [
        ("志愿者端", "浏览 · 报名 · 签到 · 服务记录 · 证明", C["teal_light"], C["teal"]),
        ("AI 对话入口", "自然语言办理 · 确认卡片 · 全程留痕", C["blue_light"], C["blue"]),
        ("组织者 / 管理员端", "活动编排 · 补录 · 证明审核 · 审计", C["amber_light"], C["amber"]),
    ]
    x = 80
    for title, sub, bg, accent in entry:
        c.rr((x, 96, x + 520, 228), fill=C["white"], outline=C["line"], radius=24)
        c.rr((x + 24, 120, x + 32, 204), fill=accent, radius=4)
        c.text((x + 55, 116), title, size=33, bold=True)
        c.text((x + 55, 170), sub, size=21, fill=C["muted"])
        x += 560
    # security bar
    c.rr((80, 268, 1720, 346), fill=C["teal_dark"], outline=C["teal_dark"], radius=22)
    c.text((900, 307), "接入层  REST /api/v1  ·  Spring Security 会话认证 + RBAC/数据范围  ·  CSRF  ·  Bean Validation  ·  统一异常与 Trace ID",
           size=26, fill=C["white"], bold=True, anchor="mm")
    c.arrow([(900, 228), (900, 268)], fill=C["teal"], width=5)
    # main app outer
    c.rr((80, 402, 1340, 900), fill=C["white"], outline=C["teal"], radius=26, width=3)
    c.text((114, 428), "益起来应用 · Spring Boot 4.1.4（模块化单体）", size=32, bold=True, fill=C["teal_dark"])
    mods = [
        ("志愿者档案", "实名资料 · 技能标签 · 汇总缓存"),
        ("志愿活动", "草稿/发布/取消 · 名额与时间窗"),
        ("报名管理", "原子占位 · 取消释放 · 重报"),
        ("签到打卡", "窗口校验 · 现场签到码 · 补录"),
        ("服务时长", "有效时长 · 不可变流水 · 冲正"),
        ("时长证明", "区间快照 · 审核 · 签发验证"),
    ]
    colors = [C["teal"], C["teal"], C["teal"], C["amber"], C["amber"], C["teal"]]
    for i, (t, sub) in enumerate(mods):
        col, row = i % 3, i // 3
        x = 112 + col * 402
        y = 494 + row * 132
        c.rr((x, y, x + 380, y + 112), fill=C["bg"], outline=C["line"], radius=18)
        c.rr((x + 18, y + 23, x + 25, y + 89), fill=colors[i], radius=3)
        c.text((x + 44, y + 15), t, size=27, bold=True)
        c.text((x + 44, y + 61), sub, size=20, fill=C["muted"])
    # AI bar
    c.rr((112, 774, 1308, 872), fill=C["blue_light"], outline="#B8CCFF", radius=18)
    c.text((140, 791), "AI 智能体适配层  ·  Spring AI 2.0.4", size=27, bold=True, fill=C["blue"])
    c.text((140, 833), "ChatClient → @Tool 门面 → 应用服务   |   会话记忆   |   两阶段确认   |   工具调用审计", size=22, fill=C["slate"])
    # side governance
    c.rr((1392, 402, 1720, 900), fill=C["slate_light"], outline=C["line"], radius=26)
    c.text((1430, 430), "任务与治理", size=30, bold=True, fill=C["slate"])
    for i, (t, sub) in enumerate([
        ("定时任务", "未签退扫描 / 到期失效\n流水与汇总缓存对账"),
        ("数据一致", "本地短事务 · 条件更新\n业务键幂等 · 乐观锁"),
        ("可观测性", "结构化日志 · Trace ID\nActuator 指标 · 审计日志"),
    ]):
        y = 502 + i * 124
        c.rr((1420, y, 1692, y + 102), fill=C["white"], outline=C["line"], radius=16)
        c.text((1442, y + 12), t, size=25, bold=True, fill=C["teal_dark"])
        c.text((1442, y + 49), sub, size=19, fill=C["muted"], spacing=3)
    # Infrastructure
    c.text((80, 948), "基础设施与外部依赖", size=25, bold=True, fill=C["teal_dark"])
    db = (80, 994, 850, 1100)
    c.rr(db, fill=C["teal_light"], outline="#9AD1C8", radius=22)
    c.text((112, 1012), "MySQL 8.4 LTS · InnoDB / utf8mb4", size=29, bold=True, fill=C["teal_dark"])
    c.text((112, 1056), "业务表 · 时长流水 · 审计 · AI 会话/待确认动作", size=21, fill=C["muted"])
    obj = (890, 994, 1220, 1100)
    c.rr(obj, fill=C["white"], outline=C["line"], radius=22)
    c.text((920, 1012), "私有存储（可插拔）", size=27, bold=True)
    c.text((920, 1056), "时长证明 PDF · 受控访问", size=21, fill=C["muted"])
    ai = (1260, 994, 1720, 1100)
    c.rr(ai, fill=C["blue_light"], outline="#9DB8FF", radius=22)
    c.text((1292, 1012), "OpenAI 兼容模型服务（外部）", size=27, bold=True, fill=C["blue"])
    c.text((1292, 1056), "HTTPS · 密钥托管 · 仅发送必要上下文", size=21, fill=C["slate"])
    # arrows to infra
    c.arrow([(500, 900), (500, 994)], fill=C["teal"], width=6)
    c.arrow([(1055, 900), (1055, 994)], fill=C["muted"], width=4, dashed=True)
    c.arrow([(1280, 872), (1355, 872), (1355, 962), (1450, 962), (1450, 994)], fill=C["blue"], width=5, dashed=True, head=17)
    c.pill((1196, 780), "HTTPS / SSE", size=19, fill=C["blue_light"], color=C["blue"], bold=True)
    c.save("fig-architecture.png")


def ai_sequence():
    c = Canvas(1800, 1200)
    # lanes
    centers = [180, 500, 840, 1150, 1500]
    titles = ["志愿者 · 前端", "AI 编排服务", "模型服务", "工具门面 @Tool", "领域服务 · MySQL"]
    subtitles = ["展示确认卡片", "ChatClient / 限流", "OpenAI 兼容", "鉴权上下文 / 校验", "事务与幂等"]
    lane_w = 300
    for cx, t, sub in zip(centers, titles, subtitles):
        c.rr((cx - lane_w / 2, 38, cx + lane_w / 2, 124), fill=C["teal_dark"] if cx != 840 else C["blue"], radius=18)
        c.text((cx, 60), t, size=27, fill=C["white"], bold=True, anchor="mm")
        c.text((cx, 99), sub, size=18, fill="#D5E8E5" if cx != 840 else "#DCE7FF", anchor="mm")
        c.dashed((cx, 130), (cx, 1174), fill=C["line"], width=3, dash=9, gap=9)
    # helper message

    def msg(y, a, b, label, color=C["teal"], dashed=False, sub=None, label_side="center"):
        ca, cb = centers[a], centers[b]
        c.arrow([(ca, y), (cb, y)], fill=color, width=5, dashed=dashed, head=17)
        if label_side == "left":
            c.text((ca + 18, y - 38), label, size=23, fill=color, bold=True)
        else:
            bbox = c.d.textbbox((0, 0), label, font=font(23, True))
            half = (bbox[2] - bbox[0]) / S / 2 + 20
            mid = (ca + cb) / 2
            c.rr((mid - half, y - 43, mid + half, y - 8), fill=C["bg"], radius=8)
            c.text(((ca + cb) / 2, y - 25), label, size=23, fill=color, bold=True, anchor="mm")
        if sub:
            c.text((ca + 22, y + 14), sub, size=20, fill=C["muted"])

    def selfnote(y, lane, lines, color=C["teal"], width=570):
        cx = centers[lane]
        x1 = cx - width / 2
        c.rr((x1, y, x1 + width, y + 72), fill=C["teal_light"] if color == C["teal"] else C["amber_light"],
             outline="#A7D7CD" if color == C["teal"] else "#F2D58D", radius=15)
        c.text((cx, y + 36), lines, size=22, fill=color, bold=True, anchor="mm")

    # 1 user asks
    msg(196, 0, 1, "“帮我报名周六的社区清洁活动”", label_side="center")
    c.text((195, 208), "① 已登录，携带会话 Cookie / CSRF Token", size=20, fill=C["muted"])
    # 2 orchestration to model
    msg(290, 1, 2, "system + 最近历史 + tools + 当前问题", color=C["blue"])
    c.text((516, 302), "② 身份只放入 ToolContext，不作为模型参数", size=20, fill=C["muted"])
    # 3 model query
    msg(390, 2, 3, "query_activities(...)", color=C["blue"])
    c.arrow([(centers[3], 390), (centers[4], 390)], fill=C["teal"], width=5, head=17)
    c.text((centers[3] + 16, 351), "只读查询", size=22, fill=C["teal"], bold=True)
    c.arrow([(centers[4], 450), (centers[3], 450)], fill=C["teal"], width=4, head=15, dashed=True)
    c.text((centers[3] + 16, 460), "返回真实名额 / 是否已报名", size=20, fill=C["muted"])
    c.arrow([(centers[3], 512), (centers[2], 512)], fill=C["teal"], width=4, head=15, dashed=True)
    c.text((centers[2] + 18, 522), "③ 工具结果回填给模型", size=20, fill=C["muted"])
    # 4 write intent
    msg(604, 2, 3, "register_activity(...)", color=C["blue"])
    c.arrow([(centers[3], 604), (centers[4], 604)], fill=C["amber"], width=5, head=17)
    c.text((centers[3] + 16, 565), "④ 校验资格 / 时间 / 名额", size=22, fill=C["amber"], bold=True)
    c.arrow([(centers[4], 666), (centers[3], 666)], fill=C["amber"], width=4, head=15, dashed=True)
    c.text((1165, 678), "仅写 ai_pending_action（PENDING，5 分钟 TTL）", size=19, fill=C["muted"])
    # 5 tool result to model, final to frontend
    c.arrow([(centers[3], 728), (centers[2], 728)], fill=C["amber"], width=4, head=15, dashed=True)
    c.text((centers[2] + 12, 738), "CONFIRMATION_REQUIRED + 待确认摘要", size=20, fill=C["amber"])
    msg(818, 1, 0, "回复 + 待确认操作卡片（不声称已报名）", color=C["amber"])
    c.text((195, 832), "⑤ 摘要：活动名 / 时间 / 地点 / 名额提示", size=20, fill=C["muted"])
    # 6 confirmation
    msg(928, 0, 1, "点击“确认报名” → confirm(token)", color=C["teal"])
    c.arrow([(centers[1], 928), (centers[4], 928)], fill=C["teal"], width=5, head=17)
    c.rr((482, 946, 1708, 1018), fill=C["teal_light"], outline="#A7D7CD", radius=15)
    c.text((506, 955), "⑥ 单事务：锁定动作 → 以服务端保存的参数执行 → 原子占位并写报名 → SUCCEEDED → 提交", size=22, fill=C["teal_dark"], bold=True)
    c.text((506, 985), "校验 token 摘要、用户、会话、TTL；重复确认返回首次结果；失败按既定语义回滚或补偿", size=19, fill=C["muted"])
    # 7 result
    c.arrow([(centers[4], 1052), (centers[1], 1052)], fill=C["teal"], width=4, head=15, dashed=True)
    c.text((880, 1062), "结果 + 最终名额 / 服务记录", size=20, fill=C["muted"])
    msg(1128, 1, 0, "“报名成功”结果卡片（或明确失败原因）", color=C["teal"])
    c.text((195, 1142), "⑦ 操作结果摘要追加到会话记忆，供下一轮引用", size=20, fill=C["muted"])
    c.save("fig-ai-sequence.png")


def er_overview():
    c = Canvas(1800, 1080)
    # Cluster backgrounds
    def cluster(box, title, sub, color, fill):
        c.rr(box, fill=fill, outline=color, radius=28, width=2)
        c.text((box[0] + 26, box[1] + 20), title, size=30, bold=True, fill=color)
        c.text((box[0] + 26, box[1] + 64), sub, size=21, fill=C["muted"])
    cluster((50, 40, 760, 540), "A  身份与志愿者档案", "账号、角色、实名资料与时长汇总缓存", C["teal"], "#EDF8F5")
    cluster((810, 40, 1750, 540), "B  活动与报名", "时间窗、容量计数与每人每活动唯一报名", C["teal"], "#EDF8F5")
    cluster((50, 580, 1750, 1040), "C  出勤、服务时长与证明", "签到记录 → 服务记录 → 不可变时长流水 → 证明快照", C["amber"], "#FFF9EC")

    def entity(box, title, lines, accent=C["teal"]):
        c.rr(box, fill=C["white"], outline=C["line"], radius=16)
        c.rr((box[0] + 1, box[1] + 1, box[2] - 1, box[1] + 46), fill=accent, radius=14)
        # square bottom corners of header
        c.d.polygon([(sc(box[0] + 1), sc(box[1] + 30)), (sc(box[2] - 1), sc(box[1] + 30)),
                     (sc(box[2] - 1), sc(box[1] + 46)), (sc(box[0] + 1), sc(box[1] + 46))], fill=accent)
        title_size = 24 if len(title) <= 22 else 21
        c.text(((box[0] + box[2]) / 2, box[1] + 23), title, size=title_size, fill=C["white"], bold=True, anchor="mm")
        yy = box[1] + 59
        for ln in lines:
            c.text((box[0] + 18, yy), ln, size=19, fill=C["muted"])
            yy += 28

    entity((90, 160, 390, 300), "sys_user", ["id PK · username UK", "password_hash · status"], C["teal_dark"])
    entity((430, 160, 735, 410), "volunteer_profile", ["id PK · user_id UK", "volunteer_no UK", "real_name · status", "skill_tags JSON", "total_minutes 缓存"], C["teal"])
    entity((110, 376, 390, 515), "sys_role / sys_user_role", ["role_code PK", "user_id + role_code UK"], C["teal_dark"])
    entity((875, 160, 1240, 350), "community_activity", ["id PK · organizer_id", "start/end · 报名/签到/签退窗", "capacity · booked_count · status", "version · cancelled_at"], C["teal"])
    entity((1310, 160, 1710, 380), "registration", ["id PK", "activity_id + volunteer_id UK", "status CONFIRMED/CANCELLED", "source · registered_at · cancel_*", "version"], C["teal"])
    entity((1310, 414, 1710, 534), "attendance_record", ["id PK · registration_id UK", "status · check_in_at · check_out_at"], C["amber"])
    # Cluster C cards
    entity((90, 700, 480, 895), "service_record", ["id PK · attendance_id UK", "volunteer_id · activity_id", "service_date · effective_minutes", "status ACTIVE/VOIDED"], C["amber"])
    entity((570, 700, 1010, 930), "service_minutes_ledger", ["id PK · biz_key UK（幂等）", "service_record_id · volunteer_id", "service_date · entry_type", "minutes_delta（可负）· created_at"], C["amber"])
    entity((1110, 700, 1710, 905), "certificate_application", ["id PK · application_no UK", "volunteer_id · period_start/end", "status · total_minutes · snapshot_json", "certificate_no / verify_code UK", "reviewed_by · issued_at"], C["amber"])
    entity((90, 940, 550, 1030), "attendance_correction", [], C["rose"])
    c.text((110, 997), "attendance_id · before/after · reason · ledger_id", size=17, fill=C["muted"])
    entity((570, 940, 1010, 1030), "audit_log（追加写）", [], C["slate"])
    c.text((590, 997), "actor · action · resource · trace_id · detail", size=16, fill=C["muted"])
    # AI small note instead of many boxes
    c.rr((1070, 925, 1710, 1030), fill=C["slate_light"], outline=C["line"], radius=16)
    c.text((1094, 937), "AI 支撑表（独立于业务域，不参与名额/时长事务）", size=19, fill=C["slate"], bold=True)
    c.text((1094, 968), "ai_chat_session · ai_chat_message · ai_pending_action", size=18, fill=C["muted"])
    c.text((1094, 997), "ai_tool_invocation · 仅存脱敏参数与结果摘要", size=18, fill=C["muted"])
    # relations
    c.arrow([(390, 230), (430, 230)], fill=C["teal"], width=4, head=13)
    c.pill((391, 202), "1 : 1", size=17, fill=C["teal_light"], color=C["teal_dark"], padx=8, pady=3)
    c.arrow([(150, 300), (150, 376)], fill=C["teal"], width=4, head=13)
    c.pill((166, 330), "N : N", size=17, fill=C["teal_light"], color=C["teal_dark"], padx=8, pady=2)
    c.arrow([(1240, 245), (1310, 245)], fill=C["teal"], width=4, head=13)
    c.pill((1242, 212), "1 : N", size=17, fill=C["teal_light"], color=C["teal_dark"], padx=8, pady=3)
    # profile to registration: route above the clusters
    c.line([(650, 160), (650, 20), (1510, 20), (1510, 160)], fill=C["teal"], width=4)
    c.arrow([(1510, 150), (1510, 160)], fill=C["teal"], width=4, head=13)
    c.pill((890, 3), "volunteer_id  1 : N  registration", size=18, fill=C["white"], color=C["teal_dark"], padx=12, pady=4)
    # registration attendance down
    c.arrow([(1510, 380), (1510, 414)], fill=C["amber"], width=4, head=13)
    c.pill((1530, 382), "1 : 0..1", size=17, fill=C["amber_light"], color=C["amber"], padx=8, pady=2)
    # attendance to service record: from left of attendance down-left along x=1030 then bottom to service record
    c.line([(1310, 468), (1035, 468), (1035, 680), (285, 680), (285, 700)], fill=C["amber"], width=4)
    c.arrow([(285, 685), (285, 700)], fill=C["amber"], width=4, head=14)
    c.pill((1046, 424), "1 : 0..1  service_record", size=18, fill=C["white"], color=C["amber"], padx=10, pady=2)
    # service_record -> ledger
    c.arrow([(480, 800), (570, 800)], fill=C["amber"], width=4, head=14)
    c.pill((475, 766), "1 : N", size=17, fill=C["amber_light"], color=C["amber"], padx=8, pady=2)
    # Better draw explicit profile -> certificate route on far left/right? label only.
    c.arrow([(735, 365), (785, 365), (785, 549), (70, 549), (70, 760), (90, 760)], fill=C["amber"], width=3, head=12)
    c.text((84, 558), "volunteer_id：一对多逻辑关联 service_record / certificate_application", size=18, fill=C["muted"])
    # certificate relation via ledger arrow? dashed
    c.arrow([(1010, 770), (1110, 770)], fill=C["muted"], width=3, head=12, dashed=True)
    c.pill((1004, 741), "期间快照", size=18, fill=C["slate_light"], color=C["slate"], padx=8, pady=2)
    c.save("fig-er-overview.png")


if __name__ == "__main__":
    architecture()
    ai_sequence()
    er_overview()
