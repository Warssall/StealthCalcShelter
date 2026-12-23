"""Pruebas de integración del servidor RMP-RELAY v1 (protocolo real sobre TCP)."""

import asyncio
import base64
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))

from refugio_relay.relay import RelayServer  # noqa: E402
from refugio_relay.storage import Storage  # noqa: E402


class Clock:
    def __init__(self):
        self.t = 1_700_000_000.0

    def __call__(self):
        return self.t


class Client:
    def __init__(self, reader, writer):
        self.r, self.w = reader, writer
        self.greeting = None

    @classmethod
    async def connect(cls, port):
        r, w = await asyncio.open_connection("127.0.0.1", port)
        c = cls(r, w)
        c.greeting = await c.line()
        return c

    async def line(self):
        raw = await asyncio.wait_for(self.r.readline(), timeout=5)
        return raw.decode().rstrip("\n")

    async def cmd(self, text, payload=None):
        self.w.write(text.encode() + b"\n")
        if payload is not None:
            self.w.write(base64.b64encode(payload) + b"\n")
        await self.w.drain()
        return await self.line()

    async def cmd_payload(self, text, payload):
        self.w.write(text.encode() + b"\n")
        self.w.write(base64.b64encode(payload) + b"\n")
        await self.w.drain()
        head = await self.line()
        body = await self.line()
        return head, base64.b64decode(body)

    async def close(self):
        self.w.close()
        try:
            await self.w.wait_closed()
        except Exception:
            pass


async def start_server():
    clock = Clock()
    storage = Storage(":memory:", clock=clock)
    server = RelayServer(storage, sweep_every=10 ** 9)
    srv = await asyncio.start_server(server.handle, "127.0.0.1", 0)
    port = srv.sockets[0].getsockname()[1]
    return srv, storage, clock, port


def run(coro):
    return asyncio.run(coro)


# ---------------------------------------------------------------------------
# Pruebas
# ---------------------------------------------------------------------------

def test_hello():
    async def go():
        srv, st, clock, port = await start_server()
        async with srv:
            c = await Client.connect(port)
            assert c.greeting.startswith("OK relay/1")
            assert (await c.cmd("HELLO relay/1 test")).startswith("OK relay/1")
            await c.close()
    run(go())


def test_full_queue_flow():
    async def go():
        srv, st, clock, port = await start_server()
        async with srv:
            c = await Client.connect(port)
            resp = await c.cmd("NEWQ 3600")
            qid, wtok, rtok = resp.split()[1:]
            body = b"cifrado opaco 123"
            r = await c.cmd("SEND %s %s %d" % (qid, wtok, len(body)), payload=body)
            msgid = r.split()[1]
            assert await c.cmd("STAT %s %s" % (qid, rtok)) == "OK 1 3600"
            # PULL: respuesta con payload
            c.w.write(("PULL %s %s 10" % (qid, rtok)).encode() + b"\n")
            await c.w.drain()
            head = await c.line()
            assert head == "MSGS 1"
            mline = await c.line()
            m_id, m_len = mline.split()
            assert m_id == msgid and int(m_len) == len(body)
            got = base64.b64decode(await c.line())
            assert got == body
            # DEL y comprobación
            assert await c.cmd("DEL %s %s %s" % (qid, rtok, msgid)) == "OK"
            assert await c.cmd("STAT %s %s" % (qid, rtok)) == "OK 0 3600"
            await c.close()
    run(go())


def test_auth_failures():
    async def go():
        srv, st, clock, port = await start_server()
        async with srv:
            c = await Client.connect(port)
            resp = await c.cmd("NEWQ 3600")
            qid, wtok, rtok = resp.split()[1:]
            bad = base64.b64encode(b"\x00" * 32).decode()
            assert (await c.cmd("SEND %s %s 3" % (qid, bad), payload=b"abc")).startswith("ERR AUTH")
            assert (await c.cmd("PULL %s %s 1" % (qid, bad))).startswith("ERR AUTH")
            assert (await c.cmd("DELQ %s %s" % (qid, bad))).startswith("ERR AUTH")
            await c.close()
    run(go())


def test_subscription_push():
    async def go():
        srv, st, clock, port = await start_server()
        async with srv:
            sub = await Client.connect(port)
            snd = await Client.connect(port)
            resp = await snd.cmd("NEWQ 3600")
            qid, wtok, rtok = resp.split()[1:]
            assert await sub.cmd("SUB %s %s" % (qid, rtok)) == "OK SUBSCRIBED"
            body = b"push-me"
            await snd.cmd("SEND %s %s %d" % (qid, wtok, len(body)), payload=body)
            head = await sub.line()
            assert head.startswith("MSG ")
            assert int(head.split()[2]) == len(body)
            assert base64.b64decode(await sub.line()) == body
            await sub.close()
            await snd.close()
    run(go())


def test_rotok_revokes_old_tokens():
    async def go():
        srv, st, clock, port = await start_server()
        async with srv:
            c = await Client.connect(port)
            resp = await c.cmd("NEWQ 3600")
            qid, wtok, rtok = resp.split()[1:]
            r = await c.cmd("ROTOK %s %s" % (qid, rtok))
            assert r.startswith("OK ")
            nwtok, nrtok = r.split()[1:]
            # los tokens antiguos dejan de funcionar
            assert (await c.cmd("SEND %s %s 2" % (qid, wtok), payload=b"xx")).startswith("ERR AUTH")
            assert (await c.cmd("STAT %s %s" % (qid, rtok))).startswith("ERR AUTH")
            # los nuevos funcionan
            assert (await c.cmd("SEND %s %s 2" % (qid, nwtok), payload=b"yy")).startswith("OK ")
            assert await c.cmd("STAT %s %s" % (qid, nrtok)) == "OK 1 3600"
            await c.close()
    run(go())


def test_delq_deletes_queue():
    async def go():
        srv, st, clock, port = await start_server()
        async with srv:
            c = await Client.connect(port)
            resp = await c.cmd("NEWQ 3600")
            qid, wtok, rtok = resp.split()[1:]
            await c.cmd("SEND %s %s 1" % (qid, wtok), payload=b"a")
            assert await c.cmd("DELQ %s %s" % (qid, rtok)) == "OK"
            assert (await c.cmd("STAT %s %s" % (qid, rtok))).startswith("ERR AUTH")
            await c.close()
    run(go())


def test_blob_flow():
    async def go():
        srv, st, clock, port = await start_server()
        async with srv:
            c = await Client.connect(port)
            r = await c.cmd("BNEW 3600")
            bid, btok = r.split()[1:]
            data = bytes(range(256)) * 10
            assert await c.cmd("BPUT %s %s 0 1 %d" % (bid, btok, len(data)), payload=data) == "OK"
            c.w.write(("BGET %s %s 0" % (bid, btok)).encode() + b"\n")
            await c.w.drain()
            head = await c.line()
            assert head.startswith("BCHUNK 0 1 ")
            assert base64.b64decode(await c.line()) == data
            assert await c.cmd("BDEL %s %s" % (bid, btok)) == "OK"
            assert (await c.cmd("BGET %s %s 0" % (bid, btok))).startswith("ERR AUTH")
            await c.close()
    run(go())


def test_ttl_expiry():
    async def go():
        srv, st, clock, port = await start_server()
        async with srv:
            c = await Client.connect(port)
            resp = await c.cmd("NEWQ 60")
            qid, wtok, rtok = resp.split()[1:]
            await c.cmd("SEND %s %s 1" % (qid, wtok), payload=b"z")
            clock.t += 61
            assert (await c.cmd("STAT %s %s" % (qid, rtok))).startswith("ERR AUTH")
            assert st.sweep() == 1
            await c.close()
    run(go())


def test_limits_and_bad_commands():
    async def go():
        srv, st, clock, port = await start_server()
        async with srv:
            c = await Client.connect(port)
            assert (await c.cmd("FOO bar")).startswith("ERR BADCMD")
            assert (await c.cmd("NEWQ nope")).startswith("ERR BADARG")
            resp = await c.cmd("NEWQ 3600")
            qid, wtok, rtok = resp.split()[1:]
            assert (await c.cmd("SEND %s %s 999999" % (qid, wtok))).startswith("ERR TOOBIG")
            # longitud declarada distinta del cuerpo
            assert (await c.cmd("SEND %s %s 5" % (qid, wtok), payload=b"abc")).startswith("ERR BADARG")
            await c.close()
    run(go())
