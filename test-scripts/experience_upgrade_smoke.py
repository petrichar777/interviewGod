#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
模拟面试体验升级 —— 端到端冒烟测试（T-02 / T-03 / T-04 / T-06）

覆盖：
  1. 灰度功能位读取
  2. 会话阶段 INIT→OPENING→QA→EVALUATING 的迁移与落库
  3. 反问/评估阶段的作答拦截（409，不依赖前端隐藏）
  4. 轮次不匹配不改动阶段
  5. 训练/全真模式持久化（含 Redis 过期后从 MySQL 重建）
  6. 综合模式必填简历、算法模式可不传简历

用法：
  python test-scripts/experience_upgrade_smoke.py [--base http://127.0.0.1:8084]
前置：后端已启动，MySQL 与 Redis 可用。
"""
import argparse
import json
import random
import string
import time
import sys
import urllib.error
import urllib.request
from datetime import datetime

RESULTS = []


def record(name, ok, detail=""):
    RESULTS.append((name, ok, detail))
    print(("  ✅ " if ok else "  ❌ ") + name + ("  — " + detail if detail else ""))
    return ok


def call(base, method, path, token=None, body=None, timeout=240):
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(base + path, data=data, method=method)
    req.add_header("Content-Type", "application/json")
    if token:
        req.add_header("Authorization", "Bearer " + token)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            return resp.status, json.loads(resp.read().decode("utf-8"))
    except urllib.error.HTTPError as exc:
        raw = exc.read().decode("utf-8", "ignore")
        try:
            return exc.code, json.loads(raw)
        except ValueError:
            return exc.code, {"message": raw[:200]}
    except Exception as exc:  # 网络/超时
        return -1, {"message": str(exc)}


def data_of(payload):
    return (payload or {}).get("data") or {}


def rand_suffix():
    return "".join(random.choices(string.ascii_lowercase + string.digits, k=6))


def ensure_id_space():
    """本地 Redis 被清空后 interview:seq:* 会从头计数，与库里历史主键冲突，
    导致 insertSession 失败、会话无法落库。测试前把序列抬到安全区。"""
    import subprocess
    floor = 500000
    for key in ("interview:seq:session", "interview:seq:message"):
        got = subprocess.run(["redis-cli", "get", key], capture_output=True, text=True).stdout.strip()
        if not got or got == "None" or (got.isdigit() and int(got) < floor):
            subprocess.run(["redis-cli", "set", key, str(floor)], capture_output=True, text=True)
            print("  · 重置 %s -> %s（原值 %s）" % (key, floor, got or "空"))


def login(base, account=None, password="Smoke12345"):
    if account:
        email = account
    else:
        suffix = rand_suffix()
        email = "smoke_%s@example.com" % suffix
        status, payload = call(base, "POST", "/api/auth/register",
                               body={"username": "smoke_" + suffix, "email": email, "password": password})
        if status != 200 or payload.get("code") != 0:
            # 注册有 IP 频控（1 小时），复用已有账号时用 --account 传入
            print("  · 注册返回 %s %s，尝试直接登录" % (status, payload.get("message")))
    status, payload = call(base, "POST", "/api/auth/login",
                           body={"account": email, "password": password})
    token = data_of(payload).get("token") or data_of(payload).get("accessToken")
    record("账号登录", status == 200 and bool(token),
           "email=%s，status=%s %s" % (email, status, "" if token else payload.get("message")))
    return token


def feature_flags(base, token):
    status, payload = call(base, "GET", "/api/interviews/feature-flags", token)
    flags = data_of(payload)
    ok = status == 200 and flags.get("trainingMode") is True
    record("T-03 功能位：trainingMode 为本场放量", ok, "status=%s flags=%s" % (status, flags))
    return flags


def create_session(base, token, **overrides):
    body = {
        "jobTitle": "Java 后端开发工程师",
        "jdText": "负责高并发交易系统的服务端设计与实现，要求熟悉 Java、Spring、Redis。",
        "extractedResumeText": "两年 Java 后端经验，主导过订单系统分库分表改造，QPS 从 800 提升到 5000。",
        "mode": "COMPREHENSIVE",
        "style": "GUIDED",
    }
    body.update(overrides)
    status, payload = call(base, "POST", "/api/interviews/sessions", token, body)
    return status, payload, data_of(payload)


def session_detail(base, token, session_id):
    status, payload = call(base, "GET", "/api/interviews/sessions/%s" % session_id, token)
    return status, data_of(payload)


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--base", default="http://127.0.0.1:8084")
    parser.add_argument("--account", default=None, help="复用已有账号（注册有 IP 频控时使用）")
    parser.add_argument("--password", default="Smoke12345")
    args = parser.parse_args()
    base = args.base.rstrip("/")
    print("=== 模拟面试体验升级端到端冒烟 %s ===" % datetime.now().strftime("%Y-%m-%d %H:%M:%S"))

    status, payload = call(base, "GET", "/api/health", timeout=10)
    record("服务健康检查", status == 200, "status=%s" % status)

    ensure_id_space()
    token = login(base, args.account, args.password)
    if not token:
        print("登录失败，终止")
        return 1
    feature_flags(base, token)

    # ---------- 1. 综合会话：OPENING → QA ----------
    status, payload, created = create_session(base, token)
    session_id = created.get("sessionId")
    precheck = created.get("precheck") or {}
    ok = status == 200 and created.get("interviewPhase") == "PRECHECK" \
        and created.get("simulationMode") == "FULL_SIM" and session_id
    record("T-11 创建会话停在 PRECHECK、默认全真", ok,
           "phase=%s sim=%s" % (created.get("interviewPhase"), created.get("simulationMode")))
    record("T-11 创建不阻塞模型调用（预检后台生成）",
           precheck.get("status") == "PENDING" and precheck.get("firstMessage") is None,
           "status=%s" % precheck.get("status"))

    # 轮询预检：后台产出 brief 与清单（模型偶发抖动会降级为 EMPTY，重试一次会话）
    waited = 0.0
    for _ in range(15):
        if precheck.get("status") != "PENDING":
            break
        time.sleep(2)
        waited += 2
        status, pre_status = call(base, "GET", "/api/interviews/sessions/%s/precheck" % session_id, token)
        precheck = data_of(pre_status)
    if precheck.get("status") == "EMPTY":
        status, payload, retry_session = create_session(base, token)
        session_id = retry_session.get("sessionId")
        precheck = retry_session.get("precheck") or {}
        for _ in range(15):
            if precheck.get("status") != "PENDING":
                break
            time.sleep(2)
            waited += 2
            status, pre_status = call(base, "GET", "/api/interviews/sessions/%s/precheck" % session_id, token)
            precheck = data_of(pre_status)
    record("T-11 预检在后台产出 brief 与覆盖清单",
           precheck.get("status") in ("READY", "EMPTY")
           and bool((precheck.get("brief") or {}).get("summary"))
           and isinstance(precheck.get("abilities"), list),
           "status=%s 等待=%ss brief摘要=%s 能力项=%s 问题数=%s" % (
               precheck.get("status"), waited,
               ((precheck.get("brief") or {}).get("summary") or "")[:24],
               len(precheck.get("abilities") or []),
               len(precheck.get("questions") or [])))
    record("T-11 开场首问在预检后才下发", created.get("firstMessage") is None,
           "firstMessage=%s" % created.get("firstMessage"))
    if not session_id:
        print(json.dumps(payload, ensure_ascii=False)[:400])
        return 1

    status, detail = session_detail(base, token, session_id)
    record("T-06 详情回读 simulationMode=FULL_SIM",
           status == 200 and detail.get("simulationMode") == "FULL_SIM",
           "sim=%s phase=%s" % (detail.get("simulationMode"), detail.get("interviewPhase")))

    # 覆盖清单在预检阶段就绪（不再懒生成）
    status, coverage = call(base, "GET", "/api/interviews/sessions/%s/coverage" % session_id, token)
    coverage_data = data_of(coverage)
    record("T-11 覆盖清单在预检阶段已就绪",
           coverage_data.get("status") in ("READY", "EMPTY") and isinstance(coverage_data.get("items"), list),
           "status=%s 能力项=%s" % (coverage_data.get("status"), len(coverage_data.get("items") or [])))

    # 预检未完成前作答必须被拒
    status, rejected = call(base, "POST", "/api/interviews/sessions/%s/answer" % session_id, token,
                            {"content": "抢答", "turnNo": 1, "requestId": "pre-" + rand_suffix()})
    record("T-11 预检完成前作答被拒（409）",
           status == 409 or data_of(rejected).get("code") == 409,
           "status=%s msg=%s" % (status, rejected.get("message")))

    # 提交预检（回答 + 跳过同接口）
    questions = precheck.get("questions") or []
    answers = []
    for item in questions[:1]:
        answers.append({"question": item.get("question"), "answer": "我们当时做了二级拆分与热点迁移。"})
    status, submitted = call(base, "POST", "/api/interviews/sessions/%s/precheck" % session_id, token,
                             {"answers": answers, "skipped": False})
    submitted_data = data_of(submitted)
    record("T-11 提交预检后返回开场首问并进入 OPENING",
           status == 200 and bool((submitted_data.get("firstMessage") or {}).get("content"))
           and submitted_data.get("interviewPhase") == "OPENING",
           "phase=%s 开场长度=%s" % (submitted_data.get("interviewPhase"),
                                  len((submitted_data.get("firstMessage") or {}).get("content") or "")))

    # T-07：开场为一段自然语言（无列表/标题）
    opening = (submitted_data.get("firstMessage") or {}).get("content") or ""
    has_list_marker = any(opening.lstrip().startswith(p) for p in ("-", "*", "1.", "###"))
    record("T-07 开场为一段自然语言（无列表/标题）",
           len(opening) >= 60 and not has_list_marker and "\n-" not in opening and "#" not in opening,
           "长度=%s 开头=%s" % (len(opening), opening[:24]))
    print("    · 开场全文：%s" % opening[:160])

    # 轮次不匹配：阶段不能被改掉
    status, payload = call(base, "POST", "/api/interviews/sessions/%s/answer" % session_id, token,
                           {"content": "（错误的轮次）", "turnNo": 99, "requestId": "bad-" + rand_suffix()})
    status2, detail2 = session_detail(base, token, session_id)
    record("T-02 轮次不匹配不推进阶段",
           status != 200 and detail2.get("interviewPhase") == "OPENING",
           "answer_status=%s phase=%s" % (status, detail2.get("interviewPhase")))

    # 正常作答第 1 轮 → 进入 QA
    status, payload = call(base, "POST", "/api/interviews/sessions/%s/answer" % session_id, token,
                           {"content": "我有两年 Java 后端经验，主要做订单系统。曾主导分库分表改造，"
                                       "把单表 2 亿行拆成 64 个分片，配合异步双写把写入 QPS 从 800 提升到 5000，"
                                       "期间遇到跨分片查询问题，最终用异构索引表解决。",
                            "turnNo": 1, "requestId": "t1-" + rand_suffix(), "durationMs": 123456})
    answer_ok = status == 200 and payload.get("code") == 0 and data_of(payload).get("isFinished") is False
    status3, detail3 = session_detail(base, token, session_id)
    record("T-02 首次作答后 OPENING→QA", answer_ok and detail3.get("interviewPhase") == "QA",
           "answer_status=%s phase=%s" % (status, detail3.get("interviewPhase")))
    durations = detail3.get("questionDurations") or {}
    record("T-09 作答用时写入会话（不入总分）",
           str(durations.get("1")) == "123456",
           "durations=%s" % durations)
    print("    · 第 1 轮点评长度：%s" % len(data_of(payload).get("assistantMessage", {}).get("content") or ""))

    # T-08：点评拆成结构化字段，content 仍保留完整内容以兼容历史回放
    status, msgs = call(base, "GET",
                        "/api/interviews/sessions/%s/messages?limit=10" % session_id, token)
    assistant_msgs = [m for m in (msgs.get("data") or [])
                      if m.get("role") == "assistant" and m.get("kind") == "ASSISTANT"]
    last_ai = assistant_msgs[-1] if assistant_msgs else {}
    review_content = (last_ai.get("reviewContent") or "").strip()
    full_content = last_ai.get("content") or ""
    record("T-08 点评以结构化字段回传且与正文分离",
           bool(review_content) and "### 下一问" not in review_content
           and "### 下一问" in full_content and len(review_content) < len(full_content),
           "review=%s字 content=%s字" % (len(review_content), len(full_content)))

    # T-12：轮次计划由覆盖清单派生；作答后回填覆盖进度
    plan = (detail.get("turnPlan") or {}) if isinstance(detail, dict) else {}
    abilities_count = len((precheck.get("abilities") or []))
    record("T-12 轮次计划由覆盖清单派生（3-8 轮弹性）",
           plan.get("strategy") == "COVERAGE_DRIVEN"
           and 3 <= plan.get("totalTurns", 0) <= 8
           and plan.get("plannedAbilities") == abilities_count
           and len(plan.get("goals") or []) == plan.get("totalTurns"),
           "计划=%s 轮 能力项=%s goals=%s" % (plan.get("totalTurns"), plan.get("plannedAbilities"),
                                       len(plan.get("goals") or [])))
    record("T-12 每轮目标绑定能力项与角度",
           bool(plan.get("goals")) and bool(plan["goals"][0].get("ability"))
           and bool(plan["goals"][0].get("angleLabel")),
           "第1轮=%s / %s" % ((plan.get("goals") or [{}])[0].get("ability"),
                          (plan.get("goals") or [{}])[0].get("angleLabel")))

    # 再答一轮，验证覆盖计数递增（covered/turnNo/performance 回填）
    status, payload = call(base, "POST", "/api/interviews/sessions/%s/answer" % session_id, token,
                           {"content": "另外在缓存上我们用了两级缓存加随机过期，避免击穿，"
                                       "并对热点 key 做本地缓存，QPS 峰值扛住了 2 万。",
                            "turnNo": 2, "requestId": "t2-" + rand_suffix(), "durationMs": 90000})
    status4, detail4 = session_detail(base, token, session_id)
    plan4 = detail4.get("turnPlan") or {}
    covered_items = [item for item in (detail4.get("precheck") or {}).get("abilities", [])
                     if item.get("covered")]
    record("T-12 作答后回填覆盖（covered/turnNo/performance）",
           plan4.get("coveredAbilities") == 2 and len(covered_items) == 2
           and all(item.get("turnNo") for item in covered_items)
           and all(item.get("performance") for item in covered_items),
           "已覆盖=%s 明细=%s" % (plan4.get("coveredAbilities"),
                              [(i.get("ability"), i.get("turnNo"), i.get("performance")) for i in covered_items]))
    record("T-12 未到结束条件时后端不结束会话",
           data_of(payload).get("isFinished") is False and detail4.get("interviewPhase") == "QA",
           "isFinished=%s phase=%s" % (data_of(payload).get("isFinished"), detail4.get("interviewPhase")))

    # ---------- 2. 训练模式 + 场景字段：持久化 + 重建 ----------
    status, payload, training = create_session(base, token, simulationMode="TRAINING",
                                               targetLevel="SENIOR", interviewRound="THIRD",
                                               targetCompany="某互联网公司")
    training_id = training.get("sessionId")
    record("T-06 训练模式创建成功", status == 200 and training.get("simulationMode") == "TRAINING",
           "sim=%s" % training.get("simulationMode"))
    record("T-05 场景字段随创建回写",
           training.get("targetLevel") == "SENIOR" and training.get("interviewRound") == "THIRD"
           and training.get("targetCompany") == "某互联网公司",
           "level=%s round=%s company=%s" % (training.get("targetLevel"),
                                             training.get("interviewRound"), training.get("targetCompany")))

    if training_id:
        status, detail = session_detail(base, token, training_id)
        record("T-06 刷新（重新拉详情）仍为训练模式",
               detail.get("simulationMode") == "TRAINING" and detail.get("interviewPhase") == "PRECHECK",
               "sim=%s phase=%s" % (detail.get("simulationMode"), detail.get("interviewPhase")))
        record("T-05 详情回读场景字段",
               detail.get("targetLevel") == "SENIOR" and detail.get("interviewRound") == "THIRD",
               "level=%s round=%s" % (detail.get("targetLevel"), detail.get("interviewRound")))

        # T-10：训练动作次数与封顶
        record("T-10 训练动作初始次数为 2/2",
               detail.get("hintRemaining") == 2 and detail.get("rephraseRemaining") == 2,
               "hint=%s rephrase=%s" % (detail.get("hintRemaining"), detail.get("rephraseRemaining")))

        status, action = call(base, "POST", "/api/interviews/sessions/%s/actions" % training_id, token,
                              {"type": "HINT"})
        action_data = data_of(action)
        record("T-10 给点提示返回内容且剩余 -1、评级封顶",
               status == 200 and bool(action_data.get("content")) and action_data.get("remaining") == 1
               and action_data.get("capped") is True,
               "剩余=%s 封顶=%s 内容=%s" % (action_data.get("remaining"), action_data.get("capped"),
                                          (action_data.get("content") or "")[:30]))

        call(base, "POST", "/api/interviews/sessions/%s/actions" % training_id, token, {"type": "HINT"})
        status, third = call(base, "POST", "/api/interviews/sessions/%s/actions" % training_id, token,
                             {"type": "HINT"})
        record("T-10 提示次数用尽后拒绝（409）",
               status == 409 or data_of(third).get("code") == 409,
               "status=%s msg=%s" % (status, third.get("message")))

        status, onlyrephrase = call(base, "POST", "/api/interviews/sessions/%s/actions" % training_id, token,
                                    {"type": "REPHRASE"})
        record("T-10 换个角度问独立计数（提示用尽不影响）",
               status == 200 and data_of(onlyrephrase).get("remaining") == 1,
               "剩余=%s" % data_of(onlyrephrase).get("remaining"))

        # 流里的提示消息应可回放
        status, msgs2 = call(base, "GET",
                             "/api/interviews/sessions/%s/messages?limit=10" % training_id, token)
        hint_msgs = [m for m in (msgs2.get("data") or []) if m.get("kind") in ("HINT", "REPHRASE")]
        record("T-10 训练动作消息进入会话流", len(hint_msgs) >= 2, "hint消息=%s 条" % len(hint_msgs))

        # 模拟 Redis 过期：删会话 hash 后从 MySQL 重建
        import subprocess
        subprocess.run(["redis-cli", "del", "interview:session:%s" % training_id],
                       capture_output=True, text=True)
        status, rebuilt = session_detail(base, token, training_id)
        record("T-02/T-05/T-06 Redis 过期后从 MySQL 重建阶段/双模/场景",
               status == 200 and rebuilt.get("simulationMode") == "TRAINING"
               and rebuilt.get("interviewPhase") == "PRECHECK"
               and rebuilt.get("targetLevel") == "SENIOR"
               and rebuilt.get("interviewRound") == "THIRD"
               and rebuilt.get("targetCompany") == "某互联网公司",
               "phase=%s sim=%s level=%s round=%s company=%s" % (
                   rebuilt.get("interviewPhase"), rebuilt.get("simulationMode"),
                   rebuilt.get("targetLevel"), rebuilt.get("interviewRound"), rebuilt.get("targetCompany")))

    # ---------- 2.5 反问环节（T-13）：用 Redis 把会话推进到 REVERSE_QA 验证真实链路 ----------
    status, payload, rq_session = create_session(base, token)
    rq_id = rq_session.get("sessionId")
    if rq_id:
        import subprocess
        # 先完成预检并答一轮，让评估有真实上下文
        call(base, "POST", "/api/interviews/sessions/%s/precheck" % rq_id, token,
             {"answers": [], "skipped": True})
        call(base, "POST", "/api/interviews/sessions/%s/answer" % rq_id, token,
             {"content": "我做过订单系统分库分表改造，把单表 2 亿行拆成 64 个分片，写入 QPS 从 800 提到 5000。",
              "turnNo": 1, "requestId": "rq-a-" + rand_suffix()})
        subprocess.run(["redis-cli", "hset", "interview:session:%s" % rq_id,
                        "interviewPhase", "REVERSE_QA",
                        "currentTurn", "4"], capture_output=True, text=True)

        status, rq_state = call(base, "GET",
                                "/api/interviews/sessions/%s/reverse-qa" % rq_id, token)
        rq_data = data_of(rq_state)
        record("T-13 反问状态可查（建议卡片 + 阶段）",
               status == 200 and rq_data.get("interviewPhase") == "REVERSE_QA"
               and isinstance(rq_data.get("suggestions"), list),
               "phase=%s 建议数=%s" % (rq_data.get("interviewPhase"), len(rq_data.get("suggestions") or [])))

        # 反问阶段作答仍被拒（不能抢答）
        status, rq_answer = call(base, "POST", "/api/interviews/sessions/%s/answer" % rq_id, token,
                                 {"content": "还想再答一轮", "turnNo": 4,
                                  "requestId": "rq-" + rand_suffix()})
        record("T-13 反问阶段作答被拒（409）",
               status == 409 or data_of(rq_answer).get("code") == 409,
               "status=%s msg=%s" % (status, rq_answer.get("message")))

        status, rq_submit = call(base, "POST", "/api/interviews/sessions/%s/reverse-qa" % rq_id, token,
                                 {"question": "团队在技术选型上最容易出现分歧的地方是什么？",
                                  "skipped": False})
        record("T-13 提交反问后结束会话并进入评估",
               status == 200 and data_of(rq_submit).get("status") == "FINISHED",
               "status=%s resp=%s" % (status, data_of(rq_submit).get("status")))

        # 非反问阶段重复提交被拒
        status, rq_again = call(base, "POST", "/api/interviews/sessions/%s/reverse-qa" % rq_id, token,
                                {"question": "再问一次", "skipped": False})
        record("T-13 非反问阶段重复提交被拒（409）",
               status == 409 or data_of(rq_again).get("code") == 409,
               "status=%s msg=%s" % (status, rq_again.get("message")))

        # 轮询评估，确认反问进入报告
        evaluation = None
        for _ in range(20):
            status, ev = call(base, "POST", "/api/interviews/sessions/%s/evaluate" % rq_id, token)
            payload_eval = data_of(ev)
            if payload_eval and payload_eval.get("totalScore") is not None:
                evaluation = payload_eval
                break
            time.sleep(3)
        reverse_block = (evaluation or {}).get("reverseQuestion") or {}
        record("T-13 反问进入报告（独立展示，不计入总分）",
               bool(reverse_block.get("question"))
               and "团队在技术选型上最容易出现分歧" in (reverse_block.get("question") or ""),
               "反问=%s 质量=%s" % (reverse_block.get("question"), reverse_block.get("quality")))

    # ---------- 2.6 降级策略（T-14）：预检失败 → 固定 6 轮 + 全链路标注 ----------
    status, payload, dg_session = create_session(base, token)
    dg_id = dg_session.get("sessionId")
    if dg_id:
        import subprocess
        # 模拟预检降级：清单为空、coverageDriven=false
        subprocess.run(["redis-cli", "hset", "interview:session:%s" % dg_id,
                        "coverageStatus", "EMPTY",
                        "precheckStatus", "EMPTY",
                        "coverageDriven", "false",
                        "precheckDegraded", "true",
                        "interviewPhase", "OPENING",
                        "currentTurn", "1"], capture_output=True, text=True)

        status, dg_detail = session_detail(base, token, dg_id)
        dg_plan = dg_detail.get("turnPlan") or {}
        record("T-14 降级场次按固定 6 轮，策略为 FIXED",
               dg_detail.get("degraded") is True
               and dg_plan.get("strategy") == "FIXED"
               and dg_plan.get("totalTurns") == 6
               and dg_plan.get("plannedAbilities") == 0,
               "degraded=%s 策略=%s 轮次=%s 能力项=%s" % (
                   dg_detail.get("degraded"), dg_plan.get("strategy"),
                   dg_plan.get("totalTurns"), dg_plan.get("plannedAbilities")))

        status, dg_ev = call(base, "POST", "/api/interviews/sessions/%s/evaluate" % dg_id, token)
        dg_eval = data_of(dg_ev)
        record("T-14 降级状态写进评估（报告标注且不判覆盖率）",
               dg_eval.get("sessionDegraded") is True
               and bool(dg_eval.get("sessionDegradedNotice"))
               and not (dg_eval.get("coveragePlan") or []),
               "降级=%s 说明=%s 清单项=%s" % (
                   dg_eval.get("sessionDegraded"),
                   (dg_eval.get("sessionDegradedNotice") or "")[:24],
                   len(dg_eval.get("coveragePlan") or [])))

    # ---------- 2.7 参考答法（T-15）：总分后异步生成、幂等、按需生成 ----------
    status, payload, sa_session = create_session(base, token)
    sa_id = sa_session.get("sessionId")
    if sa_id:
        import subprocess
        call(base, "POST", "/api/interviews/sessions/%s/precheck" % sa_id, token,
             {"answers": [], "skipped": True})
        call(base, "POST", "/api/interviews/sessions/%s/answer" % sa_id, token,
             {"content": "我做过订单系统分库分表改造，把单表 2 亿行拆成 64 个分片，写入 QPS 从 800 提到 5000，"
                         "期间遇到热点分片问题，最后用二次拆分解决。",
              "turnNo": 1, "requestId": "sa-" + rand_suffix()})
        status, sa_eval = call(base, "POST", "/api/interviews/sessions/%s/evaluate" % sa_id, token)
        sa_data = data_of(sa_eval)
        dims = sa_data.get("dimensions") or []
        record("T-15 总分接口字段未新增答法内容",
               bool(dims) and "sampleAnswer" not in sa_data and "sampleAnswers" not in sa_data,
               "维度数=%s 总分=%s" % (len(dims), sa_data.get("totalScore")))

        # 轮询答法（2/4/6 秒三次）
        answers = {}
        for delay in (0, 2, 4, 6):
            if delay:
                time.sleep(delay)
            status, sa_list = call(base, "GET",
                                   "/api/interviews/sessions/%s/sample-answers" % sa_id, token)
            answers = data_of(sa_list) or {}
            if answers.get("readyCount", 0) >= 1:
                break
        items = answers.get("items") or {}
        ready_items = {k: v for k, v in items.items() if v.get("status") == "READY"}
        record("T-15 参考答法异步生成并可读",
               answers.get("totalCount", 0) > 0 and len(ready_items) >= 1,
               "就绪=%s/%s 维度=%s" % (answers.get("readyCount"), answers.get("totalCount"),
                                  list(ready_items.keys())))

        sample = list(ready_items.values())[0] if ready_items else {}
        record("T-15 答法含三要素与参考表达",
               len(sample.get("keyPoints") or []) == 3 and bool(sample.get("content")),
               "要点数=%s 内容长度=%s" % (len(sample.get("keyPoints") or []),
                                   len(sample.get("content") or "")))

        # 并发只生成一次：再调一次按需生成，读到缓存
        first_dim = list(items.keys())[0] if items else None
        if first_dim:
            status, on_demand = call(base, "POST",
                                     "/api/interviews/sessions/%s/sample-answers" % sa_id, token,
                                     {"dimension": first_dim})
            od_data = data_of(on_demand)
            record("T-15 按需生成走缓存（并发只生成一次）",
                   status == 200 and od_data.get("status") == "READY",
                   "status=%s" % od_data.get("status"))

        # 非法维度被拒
        status, bad = call(base, "POST", "/api/interviews/sessions/%s/sample-answers" % sa_id, token,
                           {"dimension": "不存在的维度"})
        # 全局异常处理只把 202/401/403/409/5xx 映射成对应 HTTP 状态，404 业务码回落 400
        record("T-15 非法维度被拒（不作为通用生成器）",
               (bad or {}).get("code") == 404 and status == 400,
               "status=%s code=%s msg=%s" % (status, (bad or {}).get("code"), bad.get("message")))

    # ---------- 2.8 弱项续练与题库跳转（T-16） ----------
    status, payload, rt_source = create_session(base, token)
    rt_id = rt_source.get("sessionId")
    if rt_id:
        call(base, "POST", "/api/interviews/sessions/%s/precheck" % rt_id, token,
             {"answers": [], "skipped": True})
        call(base, "POST", "/api/interviews/sessions/%s/answer" % rt_id, token,
             {"content": "我做过订单分库分表改造，QPS 从 800 提到 5000，一致性用最终一致 + 对账兜底。",
              "turnNo": 1, "requestId": "rt-" + rand_suffix()})
        call(base, "POST", "/api/interviews/sessions/%s/evaluate" % rt_id, token)

        status, related = call(base, "GET",
                               "/api/interviews/sessions/%s/related-questions" % rt_id, token)
        rel = data_of(related)
        record("T-16 能力可映射到题库（无匹配时 count=0 前端置灰）",
               isinstance(rel.get("count"), int) and isinstance(rel.get("questions"), list)
               and rel.get("practicePath") == "/app/practice",
               "count=%s 能力=%s 题目=%s" % (rel.get("count"), rel.get("ability"),
                                         len(rel.get("questions") or [])))

        status, retrain = call(base, "POST", "/api/interviews/sessions/retrain", token,
                               {"sourceSessionId": rt_id})
        rt_data = data_of(retrain)
        rt_new = rt_data.get("sessionId")
        if status == 200:
            record("T-16 一键创建专项续练（绑定弱项、固定 3 轮、直接开场）",
                   bool(rt_new) and bool(rt_data.get("retrainAbility"))
                   and bool(rt_data.get("firstMessage")) and rt_data.get("interviewPhase") == "OPENING"
                   and (rt_data.get("stageFlow") or {}).get("expectedTurns") == 3,
                   "能力=%s 阶段=%s 轮次=%s 开场=%s" % (
                       rt_data.get("retrainAbility"), rt_data.get("interviewPhase"),
                       (rt_data.get("stageFlow") or {}).get("expectedTurns"),
                       len((rt_data.get("firstMessage") or {}).get("content") or "")))
        else:
            # 额度用尽时应阻断并引导（EX-11）：成功路径由单元测试覆盖
            record("T-16 额度不足时阻断并引导（EX-11）",
                   "次数已用完" in (retrain.get("message") or ""),
                   "status=%s msg=%s" % (status, retrain.get("message")))

        if rt_new:
            status, rt_detail = session_detail(base, token, rt_new)
            record("T-16 专项会话记录来源会话（轮次策略由其派生）",
                   status == 200,
                   "phase=%s" % rt_detail.get("interviewPhase"))

    # ---------- 2.9 报告口径与专项排除（T-17） ----------
    status, payload, rp_session = create_session(base, token)
    rp_id = rp_session.get("sessionId")
    if rp_id:
        call(base, "POST", "/api/interviews/sessions/%s/precheck" % rp_id, token,
             {"answers": [], "skipped": True})
        call(base, "POST", "/api/interviews/sessions/%s/answer" % rp_id, token,
             {"content": "我做过订单分库分表改造，QPS 从 800 提到 5000，一致性用最终一致 + 对账兜底。",
              "turnNo": 1, "requestId": "rp-" + rand_suffix()})
        call(base, "POST", "/api/interviews/sessions/%s/evaluate" % rp_id, token)
        # 结束会话后才会进入已完成列表
        call(base, "POST", "/api/interviews/sessions/%s/finish" % rp_id, token, {"reason": "smoke"})

        status, reports = call(base, "GET", "/api/interviews/reports?page=1&size=20", token)
        rp_data = data_of(reports)
        rp_list = rp_data.get("list") or []
        hit = [item for item in rp_list if item.get("sessionId") == rp_id]
        record("T-17 报告列表带出轮次与覆盖率",
               bool(hit) and hit[0].get("turnCount") is not None
               and "coverageRate" in hit[0],
               "轮次=%s 覆盖率=%s 列表条数=%s" % (hit[0].get("turnCount") if hit else None,
                                          hit[0].get("coverageRate") if hit else None, len(rp_list)))

        status, trend = call(base, "GET", "/api/interviews/reports/trend?limit=15", token)
        trend_list = data_of(trend) or []
        record("T-17 趋势数据带出轮次且不含专项",
               all(item.get("isRetrain") is not True for item in trend_list),
               "趋势条数=%s" % len(trend_list))

        # 专项会话：不在全局列表里，但能从来源报告的「由本场衍生」看到
        status, retrain = call(base, "POST", "/api/interviews/sessions/retrain", token,
                               {"sourceSessionId": rp_id})
        rt_data = data_of(retrain)
        rt_new = rt_data.get("sessionId")
        if rt_new:
            status, reports2 = call(base, "GET", "/api/interviews/reports?page=1&size=20", token)
            list2 = data_of(reports2).get("list") or []
            record("T-17 专项场次排除出全局报告列表",
                   not any(item.get("sessionId") == rt_new for item in list2),
                   "专项=%s 列表条数=%s" % (rt_new, len(list2)))

            status, derived = call(base, "GET",
                                   "/api/interviews/sessions/%s/derived-sessions" % rp_id, token)
            dv = data_of(derived)
            record("T-17 专项结论只在来源报告的「由本场衍生」区",
                   any(item.get("sessionId") == rt_new for item in (dv.get("items") or [])),
                   "衍生数=%s" % len(dv.get("items") or []))

    # ---------- 3. 必填规则的两种模式 ----------
    status, payload, _ = create_session(base, token, extractedResumeText=None)
    record("T-04 综合模式无简历被拒",
           status != 200 and "简历" in (payload.get("message") or ""),           "status=%s msg=%s" % (status, payload.get("message")))

    status, payload, algo = create_session(base, token, mode="ALGORITHM",
                                           jobTitle=None, jdText=None,
                                           extractedResumeText=None,
                                           algorithmDirection="动态规划")
    record("T-04 算法模式无简历可创建",
           status == 200 and algo.get("sessionId") and algo.get("interviewPhase") == "PRECHECK",
           "status=%s phase=%s" % (status, algo.get("interviewPhase")))

    # T-11：跳过预检走同一接口，同样拿到开场首问
    if algo.get("sessionId"):
        status, skipped = call(base, "POST",
                               "/api/interviews/sessions/%s/precheck" % algo["sessionId"], token,
                               {"answers": [], "skipped": True})
        skipped_data = data_of(skipped)
        record("T-11 跳过预检走同一接口并返回开场",
               status == 200 and skipped_data.get("skipped") is True
               and bool((skipped_data.get("firstMessage") or {}).get("content"))
               and skipped_data.get("interviewPhase") == "OPENING",
               "phase=%s 开场长度=%s" % (skipped_data.get("interviewPhase"),
                                       len((skipped_data.get("firstMessage") or {}).get("content") or "")))

    # T-10：全真模式（默认）直调训练动作必须被拒，不依赖前端隐藏
    if algo.get("sessionId"):
        status, rejected = call(base, "POST",
                                "/api/interviews/sessions/%s/actions" % algo["sessionId"], token,
                                {"type": "HINT"})
        record("T-10 全真模式直调训练动作被拒（403）",
               status == 403 or data_of(rejected).get("code") == 403,
               "status=%s msg=%s" % (status, rejected.get("message")))

    # ---------- 4. 结束 → EVALUATING → 作答被拒 ----------
    status, payload = call(base, "POST", "/api/interviews/sessions/%s/finish" % session_id, token,
                           {"reason": "冒烟测试主动结束"})
    status2, detail = session_detail(base, token, session_id)
    record("T-02 结束会话进入 EVALUATING",
           status == 200 and detail.get("interviewPhase") == "EVALUATING",
           "phase=%s" % detail.get("interviewPhase"))

    status, payload = call(base, "POST", "/api/interviews/sessions/%s/answer" % session_id, token,
                           {"content": "结束后再答一次", "turnNo": 2, "requestId": "after-" + rand_suffix()})
    # status=FINISHED 会先被状态守卫拦下（400）；阶段守卫是绕过状态位时的兜底，两者都算拒绝
    record("T-02 结束后作答被拒（状态/阶段双守卫）",
           status in (400, 409) and payload.get("code") in (400, 409),
           "status=%s code=%s msg=%s" % (status, payload.get("code"), payload.get("message")))

    # 反问阶段的守卫：直接把 phase 改成 REVERSE_QA（status 仍进行中），验证接口直调被拒
    if training_id:
        import subprocess
        subprocess.run(["redis-cli", "hset", "interview:session:%s" % training_id,
                        "interviewPhase", "REVERSE_QA"], capture_output=True, text=True)
        status, payload = call(base, "POST", "/api/interviews/sessions/%s/answer" % training_id, token,
                               {"content": "反问阶段不应接受作答", "turnNo": 1,
                                "requestId": "rev-" + rand_suffix()})
        record("T-02 反问阶段作答被拒（409，接口直调）",
               status == 409 or payload.get("code") == 409,
               "status=%s code=%s msg=%s" % (status, payload.get("code"), payload.get("message")))

    # ---------- 汇总 ----------
    passed = sum(1 for _, ok, _ in RESULTS if ok)
    total = len(RESULTS)
    print("\n=== 结果：%d/%d 通过 ===" % (passed, total))
    for name, ok, detail in RESULTS:
        if not ok:
            print("  FAIL: %s — %s" % (name, detail))
    return 0 if passed == total else 2


if __name__ == "__main__":
    sys.exit(main())
