#!/usr/bin/env python3
"""
Painel do Estrategista — ATKAFK Muse
=====================================
Companheiro local do mod: le config/automine-state.json (publicado pelo
mod a cada ~20 ticks), mostra o estado ao vivo, manda missao com um
comando (escreve config/automine-mission.json) e grava uma "caixa-preta"
da sessao: logs/sessao-*.jsonl + relatorio .md ao sair.

Sem dependencias: so Python 3.9+ da biblioteca padrao.

Uso:
  python painel_estrategista.py              # procura o .minecraft sozinho
  python painel_estrategista.py --config "C:\\...\\.minecraft\\config"
  python painel_estrategista.py --simular    # estado falso, pra testar

Comandos no painel: caca | explora | volta [x z] | parado | auto |
                    status | relatorio | ajuda | sair
"""
from __future__ import annotations

import argparse
import json
import math
import os
import random
import sys
import threading
import time
from collections import Counter
from datetime import datetime
from pathlib import Path

MISSIONS = {
    "caca": "HUNT", "caça": "HUNT", "hunt": "HUNT",
    "explora": "EXPLORE", "explore": "EXPLORE",
    "parado": "IDLE", "idle": "IDLE",
    "volta": "RETURN_BASE", "return": "RETURN_BASE",
}

STATE_PT = {
    "ESCAPE": "FUGINDO", "RECOVER": "RECUPERANDO", "EAT": "COMENDO",
    "COMBAT": "COMBATENDO", "HUNT": "CAÇANDO", "EXPLORE": "EXPLORANDO",
    "RETURN_BASE": "VOLTANDO PRA BASE", "IDLE": "PARADO",
}


def find_config(explicit: str | None) -> Path | None:
    candidates: list[Path] = []
    if explicit:
        p = Path(explicit).expanduser()
        candidates += [p, p / "config"]
    appdata = os.environ.get("APPDATA")
    if appdata:
        candidates.append(Path(appdata) / ".minecraft" / "config")
    candidates += [
        Path.home() / ".minecraft" / "config",
        Path.cwd() / "config",
        Path.cwd(),
    ]
    for c in candidates:
        if (c / "automine-state.json").exists() or (c / "automine-mission.json").exists():
            return c
    # Nenhum arquivo ainda: se a pasta config padrao existe, usa ela
    # (o mod cria os arquivos quando entrar no mundo e apertar J).
    for c in candidates:
        if c.name == "config" and c.parent.name == ".minecraft" and c.parent.exists():
            c.mkdir(parents=True, exist_ok=True)
            return c
    return candidates[0] if explicit else None


class Session:
    def __init__(self, config_dir: Path):
        self.config = config_dir
        self.state_file = config_dir / "automine-state.json"
        self.mission_file = config_dir / "automine-mission.json"
        self.started = time.time()
        self.events: list[dict] = []
        self.samples = 0
        self.min_health = math.inf
        self.max_threats = 0
        self.distance = 0.0
        self.state_seconds: Counter = Counter()
        self.last: dict | None = None
        self.last_at = 0.0
        self._stuck_anchor: tuple[float, float, float] | None = None
        self._stuck_since = 0.0
        self._stuck_warned = False
        self._lock = threading.Lock()
        log_dir = Path(__file__).resolve().parent / "logs"
        log_dir.mkdir(exist_ok=True)
        stamp = datetime.now().strftime("%Y%m%d-%H%M%S")
        self.log_file = log_dir / f"sessao-{stamp}.jsonl"
        self.report_file = log_dir / f"sessao-{stamp}-relatorio.md"

    # ---------- registro ----------
    def event(self, kind: str, msg: str, state: dict | None = None) -> None:
        entry = {"t": round(time.time() - self.started, 1), "kind": kind, "msg": msg}
        if state:
            entry["state"] = state
        with self._lock:
            self.events.append(entry)
            with self.log_file.open("a", encoding="utf-8") as fh:
                fh.write(json.dumps(entry, ensure_ascii=False) + "\n")
        clock = datetime.now().strftime("%H:%M:%S")
        print(f"\n[{clock}] {msg}\n> ", end="", flush=True)

    def observe(self, s: dict) -> None:
        now = time.time()
        prev, prev_at = self.last, self.last_at
        self.samples += 1
        self.min_health = min(self.min_health, float(s.get("health", 99)))
        self.max_threats = max(self.max_threats, int(s.get("threatCount", 0)))
        if prev:
            dt = min(now - prev_at, 5.0)
            self.state_seconds[prev.get("state", "?")] += dt
            step = math.dist(
                (prev.get("x", 0), prev.get("y", 0), prev.get("z", 0)),
                (s.get("x", 0), s.get("y", 0), s.get("z", 0)),
            )
            if step < 50:  # ignora teleporte/respawn
                self.distance += step
            if s.get("state") != prev.get("state"):
                self.event("estado",
                           f"Estado: {STATE_PT.get(prev.get('state'), prev.get('state'))}"
                           f" -> {STATE_PT.get(s.get('state'), s.get('state'))}"
                           f" | vida {s.get('health')} fome {s.get('food')}"
                           f" ameacas {s.get('threatCount')}", s)
            drop = float(prev.get("health", 0)) - float(s.get("health", 0))
            if drop >= 2:
                self.event("dano", f"⚠ Levou {drop:.0f} de dano (vida {s.get('health')})"
                                   f" em {s.get('state')}, ameaca mais perto:"
                                   f" {s.get('nearestThreatDist')} blocos", s)
        health, food, arrows = s.get("health", 99), s.get("food", 99), s.get("arrows", 99)
        if health <= 0 and (not prev or prev.get("health", 1) > 0):
            self.event("morte", f"💀 MORREU em x={s.get('x')} y={s.get('y')} z={s.get('z')}"
                                f" (estado {s.get('state')}, ameacas {s.get('threatCount')})", s)
        elif health <= 6 and (not prev or prev.get("health", 99) > 6):
            self.event("alerta", f"🩸 Vida critica: {health}", s)
        if food <= 6 and (not prev or prev.get("food", 99) > 6):
            self.event("alerta", f"🍗 Fome critica: {food} (comida no inventario: {s.get('foodItems')})", s)
        if arrows == 0 and prev and prev.get("arrows", 1) > 0:
            self.event("alerta", "🏹 Flechas acabaram", s)
        # travado: quase nao se mexeu por 30s num estado ativo
        pos = (s.get("x", 0), s.get("y", 0), s.get("z", 0))
        if s.get("state") in ("HUNT", "EXPLORE", "COMBAT"):
            if self._stuck_anchor is None or math.dist(self._stuck_anchor, pos) > 2:
                self._stuck_anchor, self._stuck_since, self._stuck_warned = pos, now, False
            elif now - self._stuck_since > 30 and not self._stuck_warned:
                self._stuck_warned = True
                self.event("travado", f"🧱 Possivel travamento: 30s quase parado em"
                                      f" x={pos[0]} y={pos[1]} z={pos[2]} ({s.get('state')})", s)
        else:
            self._stuck_anchor = None
        self.last, self.last_at = s, now

    # ---------- missao ----------
    def set_mission(self, goal: str, base: tuple[float, float] | None = None) -> None:
        payload: dict = {"goal": goal}
        if base:
            payload["baseX"], payload["baseZ"] = base
        tmp = self.mission_file.with_suffix(".tmp")
        tmp.write_text(json.dumps(payload), encoding="utf-8")
        tmp.replace(self.mission_file)
        self.event("missao", f"🎯 Missao enviada: {goal}" + (f" base={base}" if base else ""))

    def clear_mission(self) -> None:
        self.mission_file.unlink(missing_ok=True)
        self.event("missao", "🤖 Missao removida: mod no automatico")

    # ---------- relatorio ----------
    def report(self) -> Path:
        dur = time.time() - self.started
        lines = [
            "# Sessao ATKAFK Muse — caixa-preta",
            "",
            f"- Inicio: {datetime.fromtimestamp(self.started):%Y-%m-%d %H:%M:%S}",
            f"- Duracao: {dur/60:.1f} min | amostras: {self.samples}",
            f"- Vida minima: {self.min_health if self.min_health != math.inf else '—'}",
            f"- Maximo de ameacas ao mesmo tempo: {self.max_threats}",
            f"- Distancia percorrida (aprox.): {self.distance:.0f} blocos",
            "",
            "## Tempo por estado",
            "",
        ]
        for state, secs in self.state_seconds.most_common():
            lines.append(f"- {STATE_PT.get(state, state)}: {secs/60:.1f} min")
        lines += ["", "## Eventos", ""]
        for e in self.events:
            lines.append(f"- [{e['t']/60:6.1f} min] {e['msg']}")
        if self.last:
            s = self.last
            lines += ["", "## Ultimo estado conhecido", "",
                      f"x={s.get('x')} y={s.get('y')} z={s.get('z')} | vida {s.get('health')}"
                      f" | fome {s.get('food')} | flechas {s.get('arrows')}"
                      f" | estado {s.get('state')} | distancia da base {s.get('distanceToBase')}"]
        self.report_file.write_text("\n".join(lines) + "\n", encoding="utf-8")
        return self.report_file


def watcher(session: Session, stop: threading.Event) -> None:
    last_stamp = None
    warned_missing = False
    while not stop.is_set():
        try:
            stamp = session.state_file.stat().st_mtime_ns
            if stamp != last_stamp:
                last_stamp = stamp
                warned_missing = False
                session.observe(json.loads(session.state_file.read_text(encoding="utf-8")))
        except FileNotFoundError:
            if not warned_missing:
                warned_missing = True
                print(f"\n⏳ Aguardando o mod publicar estado em {session.state_file}"
                      f"\n   (entra no mundo e aperta J pra ligar o autoplay)\n> ",
                      end="", flush=True)
        except (json.JSONDecodeError, OSError):
            pass  # leitura no meio da escrita do mod; tenta no proximo ciclo
        stop.wait(0.5)


def simulator(session: Session, stop: threading.Event) -> None:
    """Estado falso andando/caçando, so pra testar o painel sem o jogo."""
    x, z, health, food, arrows = 120.0, -340.0, 20.0, 18, 24
    states = ["HUNT", "HUNT", "COMBAT", "ESCAPE", "RECOVER", "EAT", "EXPLORE"]
    tick = 0
    while not stop.is_set():
        tick += 1
        state = states[(tick // 6) % len(states)]
        x += random.uniform(-3, 3); z += random.uniform(-3, 3)
        if state in ("COMBAT", "ESCAPE"):
            health = max(4.0, health - random.choice([0, 0, 2, 3]))
            arrows = max(0, arrows - random.choice([0, 1]))
        elif state in ("RECOVER", "EAT"):
            health = min(20.0, health + 1); food = max(0, food - (tick % 7 == 0))
        payload = {
            "x": round(x, 1), "y": 64.0, "z": round(z, 1),
            "health": health, "maxHealth": 20.0, "food": food, "saturation": 4.5,
            "arrows": arrows, "foodItems": 5,
            "threatCount": 2 if state in ("COMBAT", "ESCAPE") else 0,
            "nearestThreatDist": 3.2 if state == "ESCAPE" else -1,
            "state": state, "mission": None, "distanceToBase": round(abs(x - 120), 1),
        }
        session.state_file.write_text(json.dumps(payload), encoding="utf-8")
        stop.wait(1.0)


def show_status(session: Session) -> None:
    s = session.last
    if not s:
        print("Ainda sem estado do mod. Entra no mundo e aperta J.")
        return
    age = time.time() - session.last_at
    print(f"{STATE_PT.get(s.get('state'), s.get('state'))} | vida {s.get('health')}/{s.get('maxHealth')}"
          f" | fome {s.get('food')} | flechas {s.get('arrows')} | comida {s.get('foodItems')}"
          f" | ameacas {s.get('threatCount')} (mais perto: {s.get('nearestThreatDist')})")
    print(f"pos x={s.get('x')} y={s.get('y')} z={s.get('z')} | base a {s.get('distanceToBase')} blocos"
          f" | missao: {s.get('mission') or 'automatico'} | atualizado ha {age:.0f}s")


HELP = """Comandos:
  caca          missao HUNT (cacar)
  explora       missao EXPLORE
  volta [x z]   missao RETURN_BASE (sem x z usa a base do mod)
  parado        missao IDLE (fica parado; sobrevivencia continua valendo)
  auto          remove a missao, mod decide sozinho
  status        estado atual
  relatorio     grava o relatorio da sessao agora
  sair          encerra e grava o relatorio"""


def main() -> int:
    ap = argparse.ArgumentParser(description="Painel do Estrategista — ATKAFK Muse")
    ap.add_argument("--config", help="pasta config do Minecraft (ou a .minecraft)")
    ap.add_argument("--simular", action="store_true", help="gera estado falso pra testar")
    args = ap.parse_args()

    config = find_config(args.config)
    if config is None:
        print("Nao achei a pasta do Minecraft.")
        raw = input("Cola o caminho da pasta .minecraft (ou da config): ").strip().strip('"')
        config = find_config(raw)
        if config is None:
            print("Caminho nao reconhecido. Tenta de novo com --config.")
            return 1
    config.mkdir(parents=True, exist_ok=True)

    session = Session(config)
    stop = threading.Event()
    threading.Thread(target=watcher, args=(session, stop), daemon=True).start()
    if args.simular:
        threading.Thread(target=simulator, args=(session, stop), daemon=True).start()
        print("🧪 Modo simulacao: estado falso, sem jogo.")
    print(f"🎛  Painel do Estrategista — ATKAFK Muse")
    print(f"   config: {config}")
    print(f"   caixa-preta: {session.log_file}")
    print(HELP)

    try:
        while True:
            try:
                raw = input("> ").strip().lower()
            except EOFError:
                break
            if not raw:
                continue
            parts = raw.split()
            cmd = parts[0]
            if cmd in ("sair", "quit", "exit"):
                break
            elif cmd in ("ajuda", "help", "?"):
                print(HELP)
            elif cmd == "status":
                show_status(session)
            elif cmd in ("relatorio", "relatório", "report"):
                print(f"📄 Relatorio: {session.report()}")
            elif cmd == "auto":
                session.clear_mission()
            elif cmd in MISSIONS:
                base = None
                if MISSIONS[cmd] == "RETURN_BASE" and len(parts) >= 3:
                    try:
                        base = (float(parts[1]), float(parts[2]))
                    except ValueError:
                        print("Uso: volta <x> <z>  (ou so 'volta')")
                        continue
                session.set_mission(MISSIONS[cmd], base)
            else:
                print(f"Comando nao reconhecido: {cmd!r}. Digita 'ajuda'.")
    except KeyboardInterrupt:
        pass
    finally:
        stop.set()
        print(f"\n📄 Relatorio da sessao: {session.report()}")
        print("Manda esse arquivo pro Muse que ele le a caixa-preta e ajusta o cerebro. ⛏")
    return 0


if __name__ == "__main__":
    sys.exit(main())
