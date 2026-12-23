"""Refugio Relay — servidor de retransmisión RMP-RELAY v1 (protocol/SPEC.md §7).

Sin dependencias de terceros (solo biblioteca estándar de Python). Sin registros
de contenido; los registros de proceso (opcional) nunca incluyen tokens ni cuerpos.
"""

import asyncio
import base64
import logging
import ssl

from .storage import (
    MAX_BLOB_CHUNK, MAX_MSG, MAX_TTL, Storage, b64, unb64,
)

log = logging.getLogger("refugio.relay")

SERVER_ID = "refugio-relay/1"


class ClientError(Exception):
    def __init__(self, code, desc):
        super().__init__(desc)
        self.code = code
        self.desc = desc


def _parse_ttl(token: str) -> int:
    try:
        return int(token)
    except ValueError:
        raise ClientError("BADARG", "ttl inválido")


def _parse_bytes(token: str, name: str) -> bytes:
    try:
        return unb64(token)
    except Exception:
        raise ClientError("BADARG", "%s inválido" % name)


class Connection:
    """Una conexión TCP: despacha líneas según RMP-RELAY v1."""

    def __init__(self, server, reader, writer):
        self.server = server
        self.reader = reader
        self.writer = writer
        self.subscribed = None  # qid
        self.push = asyncio.Queue()
        self.closed = False

    async def send_line(self, line: str):
        self.writer.write(line.encode("utf-8") + b"\n")
        await self.writer.drain()

    async def send_payload(self, header: str, data: bytes):
        self.writer.write(header.encode("utf-8") + b"\n")
        self.writer.write(b64(data).encode("ascii") + b"\n")
        await self.writer.drain()

    async def read_line(self) -> str:
        line = await self.reader.readline()
        if not line:
            raise ConnectionError("cliente desconectado")
        return line.decode("utf-8", "strict").rstrip("\n")

    async def read_payload(self, length: int) -> bytes:
        b64line = await self.read_line()
        try:
            data = base64.b64decode(b64line, validate=True)
        except Exception:
            raise ClientError("BADARG", "cuerpo b64 inválido")
        if len(data) != length:
            raise ClientError("BADARG", "longitud no coincide")
        return data

    # -- bucles ------------------------------------------------------------

    async def run(self):
        writer_task = asyncio.create_task(self.push_writer())
        try:
            await self.send_line("OK relay/1 %s" % SERVER_ID)
            while True:
                line = await self.read_line()
                if not line.strip():
                    continue
                try:
                    await self.dispatch(line)
                except ClientError as e:
                    # Error recuperable: se informa y la conexión continúa.
                    await self.send_line("ERR %s %s" % (e.code, e.desc))
        except (ConnectionError, asyncio.IncompleteReadError):
            pass
        finally:
            self.closed = True
            if self.subscribed is not None:
                self.server.unsubscribe(self.subscribed, self)
            writer_task.cancel()
            try:
                await writer_task
            except (asyncio.CancelledError, Exception):
                pass
            try:
                self.writer.close()
            except Exception:
                pass

    async def push_writer(self):
        """Envía mensajes de suscripción encolados por el servidor."""
        try:
            while True:
                msgid, body = await self.push.get()
                await self.send_payload("MSG %s %d" % (msgid, len(body)), body)
        except (asyncio.CancelledError, ConnectionError):
            pass

    async def dispatch(self, line: str):
        parts = line.split(" ")
        cmd = parts[0]
        handler = {
            "HELLO": self.h_hello, "NEWQ": self.h_newq, "SEND": self.h_send,
            "PULL": self.h_pull, "DEL": self.h_del, "SUB": self.h_sub,
            "STAT": self.h_stat, "ROTOK": self.h_rotok, "DELQ": self.h_delq,
            "BNEW": self.h_bnew, "BPUT": self.h_bput, "BGET": self.h_bget,
            "BDEL": self.h_bdel,
        }.get(cmd)
        if handler is None:
            raise ClientError("BADCMD", "comando desconocido")
        await handler(parts)
        self.server.sweep_maybe()

    # -- comandos ----------------------------------------------------------

    async def h_hello(self, parts):
        await self.send_line("OK relay/1 %s" % SERVER_ID)

    async def h_newq(self, parts):
        if len(parts) != 2:
            raise ClientError("BADARG", "NEWQ <ttl>")
        qid, wtok, rtok = self.server.storage.new_queue(_parse_ttl(parts[1]))
        await self.send_line("OK %s %s %s" % (b64(qid), b64(wtok), b64(rtok)))

    async def h_send(self, parts):
        if len(parts) != 4:
            raise ClientError("BADARG", "SEND <qid> <wtok> <len>")
        qid = _parse_bytes(parts[1], "qid")
        wtok = _parse_bytes(parts[2], "wtok")
        try:
            length = int(parts[3])
        except ValueError:
            raise ClientError("BADARG", "len inválido")
        if length < 0 or length > MAX_MSG:
            raise ClientError("TOOBIG", "mensaje demasiado grande")
        # El cuerpo se consume SIEMPRE para mantener la sincronía del flujo.
        body = await self.read_payload(length)
        st = self.server.storage
        if not st.check_wtok(qid, wtok):
            raise ClientError("AUTH", "no autorizado")
        try:
            msgid = st.add_msg(qid, body)
        except OverflowError:
            raise ClientError("FULL", "cola llena")
        self.server.notify(qid, msgid, body)
        await self.send_line("OK %s" % msgid)

    async def h_pull(self, parts):
        if len(parts) != 4:
            raise ClientError("BADARG", "PULL <qid> <rtok> <max>")
        qid = _parse_bytes(parts[1], "qid")
        rtok = _parse_bytes(parts[2], "rtok")
        st = self.server.storage
        if not st.check_rtok(qid, rtok):
            raise ClientError("AUTH", "no autorizado")
        msgs = st.pull_msgs(qid, int(parts[3]))
        await self.send_line("MSGS %d" % len(msgs))
        for msgid, body in msgs:
            await self.send_payload("%s %d" % (msgid, len(body)), body)

    async def h_del(self, parts):
        if len(parts) < 3:
            raise ClientError("BADARG", "DEL <qid> <rtok> <msgid>...")
        qid = _parse_bytes(parts[1], "qid")
        rtok = _parse_bytes(parts[2], "rtok")
        st = self.server.storage
        if not st.check_rtok(qid, rtok):
            raise ClientError("AUTH", "no autorizado")
        st.del_msgs(qid, parts[3:])
        await self.send_line("OK")

    async def h_sub(self, parts):
        if len(parts) != 3:
            raise ClientError("BADARG", "SUB <qid> <rtok>")
        qid = _parse_bytes(parts[1], "qid")
        rtok = _parse_bytes(parts[2], "rtok")
        st = self.server.storage
        if not st.check_rtok(qid, rtok):
            raise ClientError("AUTH", "no autorizado")
        if self.subscribed is not None:
            self.server.unsubscribe(self.subscribed, self)
        self.subscribed = qid
        self.server.subscribe(qid, self)
        await self.send_line("OK SUBSCRIBED")
        # Reenviar pendientes no confirmados.
        for msgid, body in st.pull_msgs(qid, 100):
            await self.send_payload("MSG %s %d" % (msgid, len(body)), body)

    async def h_stat(self, parts):
        if len(parts) != 3:
            raise ClientError("BADARG", "STAT <qid> <rtok>")
        qid = _parse_bytes(parts[1], "qid")
        rtok = _parse_bytes(parts[2], "rtok")
        st = self.server.storage
        if not st.check_rtok(qid, rtok):
            raise ClientError("AUTH", "no autorizado")
        await self.send_line("OK %d %d" % (st.count_msgs(qid), st.queue_ttl(qid)))

    async def h_rotok(self, parts):
        if len(parts) != 3:
            raise ClientError("BADARG", "ROTOK <qid> <rtok>")
        qid = _parse_bytes(parts[1], "qid")
        rtok = _parse_bytes(parts[2], "rtok")
        res = self.server.storage.rotate_tokens(qid, rtok)
        if res is None:
            raise ClientError("AUTH", "no autorizado")
        await self.send_line("OK %s %s" % (b64(res[0]), b64(res[1])))

    async def h_delq(self, parts):
        if len(parts) != 3:
            raise ClientError("BADARG", "DELQ <qid> <rtok>")
        qid = _parse_bytes(parts[1], "qid")
        rtok = _parse_bytes(parts[2], "rtok")
        if not self.server.storage.delete_queue(qid, rtok):
            raise ClientError("AUTH", "no autorizado")
        await self.send_line("OK")

    async def h_bnew(self, parts):
        if len(parts) != 2:
            raise ClientError("BADARG", "BNEW <ttl>")
        bid, btok = self.server.storage.new_blob(_parse_ttl(parts[1]))
        await self.send_line("OK %s %s" % (b64(bid), b64(btok)))

    async def h_bput(self, parts):
        if len(parts) != 6:
            raise ClientError("BADARG", "BPUT <bid> <btok> <idx> <final> <len>")
        bid = _parse_bytes(parts[1], "bid")
        btok = _parse_bytes(parts[2], "btok")
        try:
            idx, final, length = int(parts[3]), parts[4], int(parts[5])
        except ValueError:
            raise ClientError("BADARG", "argumento inválido")
        if final not in ("0", "1"):
            raise ClientError("BADARG", "final debe ser 0|1")
        if length < 0 or length > MAX_BLOB_CHUNK:
            raise ClientError("TOOBIG", "trozo demasiado grande")
        # El trozo se consume SIEMPRE para mantener la sincronía del flujo.
        data = await self.read_payload(length)
        st = self.server.storage
        if not st.check_btok(bid, btok):
            raise ClientError("AUTH", "no autorizado")
        if not st.put_chunk(bid, idx, final == "1", data):
            raise ClientError("TOOBIG", "blob demasiado grande")
        await self.send_line("OK")

    async def h_bget(self, parts):
        if len(parts) != 4:
            raise ClientError("BADARG", "BGET <bid> <btok> <idx>")
        bid = _parse_bytes(parts[1], "bid")
        btok = _parse_bytes(parts[2], "btok")
        st = self.server.storage
        if not st.check_btok(bid, btok):
            raise ClientError("AUTH", "no autorizado")
        chunk = st.get_chunk(bid, int(parts[3]))
        if chunk is None:
            raise ClientError("NOTFOUND", "trozo no encontrado")
        data, final = chunk
        await self.send_payload("BCHUNK %d %d %d" % (int(parts[3]), 1 if final else 0,
                                                     len(data)), data)

    async def h_bdel(self, parts):
        if len(parts) != 3:
            raise ClientError("BADARG", "BDEL <bid> <btok>")
        bid = _parse_bytes(parts[1], "bid")
        btok = _parse_bytes(parts[2], "btok")
        if not self.server.storage.delete_blob(bid, btok):
            raise ClientError("AUTH", "no autorizado")
        await self.send_line("OK")


class RelayServer:
    def __init__(self, storage: Storage, sweep_every: float = 60.0):
        self.storage = storage
        self.subs = {}  # qid -> set(Connection)
        self.sweep_every = sweep_every
        self._sweep_counter = 0

    def subscribe(self, qid, conn):
        self.subs.setdefault(qid, set()).add(conn)

    def unsubscribe(self, qid, conn):
        conns = self.subs.get(qid)
        if conns:
            conns.discard(conn)
            if not conns:
                del self.subs[qid]

    def notify(self, qid, msgid, body):
        for conn in list(self.subs.get(qid, ())):
            conn.push.put_nowait((msgid, body))

    def sweep_maybe(self):
        self._sweep_counter += 1
        if self._sweep_counter >= 20:
            self._sweep_counter = 0
            self.storage.sweep()

    async def handle(self, reader, writer):
        await Connection(self, reader, writer).run()


async def run_server(host: str, port: int, storage: Storage,
                     ssl_context: ssl.SSLContext | None = None):
    server = RelayServer(storage)
    srv = await asyncio.start_server(server.handle, host, port, ssl=ssl_context)
    async with srv:
        await srv.serve_forever()
