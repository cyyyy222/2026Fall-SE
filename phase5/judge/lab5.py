"""实验五公开自测。解压后用 python lab5.py --help 查看用法。"""
import argparse
import asyncio
import csv
import getpass
import http.client
import http.cookiejar
import io
import json
import os
import posixpath
import re
import secrets
import subprocess
import sys
import time
from dataclasses import dataclass
from html import escape
from pathlib import Path
from urllib.request import Request

if sys.version_info < (3, 11):
    raise SystemExit('请使用 Python 3.11 或更高版本。')

from public_rules import (AUTO, NAMES, PACKAGE, PUBLIC, PUBLIC_RESTART, Judge,
                          Mismatch, Uncertain, require)


@dataclass
class Reply:
    status: int
    headers: dict
    body: bytes
    started: int
    elapsed: int
    endpoint: str


class Response(http.client.HTTPResponse):
    def _read_and_discard_trailer(self):
        # http.client tolerates EOF after the zero chunk. HTTPX requires the final blank line.
        remaining = 16384
        while True:
            line = self.fp.readline(remaining + 1)
            remaining -= len(line)
            if not line or remaining < 0:
                raise http.client.IncompleteRead(b'')
            if line in (b'\r\n', b'\n'):
                return


def read_body(response, method, headers):
    # Match HTTPX/h11 framing. Only identical repeated lengths are unambiguous.
    length = None
    if 'content-length' in headers:
        values = {part.strip() for part in headers['content-length'].split(',')}
        if len(values) != 1 or not re.fullmatch(r'[0-9]{1,20}', next(iter(values))):
            raise Uncertain('HTTP 响应的 Content-Length 无效或冲突')
        headers['content-length'] = values.pop()
        length = int(headers['content-length'])
    if 'transfer-encoding' in headers:
        if headers['transfer-encoding'].strip().lower() != 'chunked' or not response.chunked:
            raise Uncertain('HTTP 响应的 Transfer-Encoding 无效')
        length = None
    if method == 'HEAD' or response.status in (204, 304) or 100 <= response.status < 200:
        return b''
    # A bounded read can return short at EOF without raising IncompleteRead.
    limit = 65536
    data = response.read(min(length, limit + 1) if length is not None else limit + 1)
    require(len(data) <= limit, '响应正文超过 64 KiB')
    if length is not None and len(data) != length:
        raise Uncertain('HTTP 响应不完整，收到的正文短于 Content-Length')
    return data


def exchange(port, method, path, headers, body, started, epoch, cookies):
    # Request supplies CookieJar with origin and path only. All network I/O stays on loopback.
    request = Request(f'http://127.0.0.1:{port}{path}', method=method)
    cookies.add_cookie_header(request)
    if cookie := request.get_header('Cookie'):
        headers['Cookie'] = cookie
    connection = http.client.HTTPConnection('127.0.0.1', port, timeout=2)
    connection.response_class = Response
    try:
        connection.connect()
        connection.sock.settimeout(3)
        connection.request(method, path, body, headers)
        with connection.getresponse() as response:
            fields = response.getheaders()
            require(sum(len(k) + len(v) for k, v in fields) <= 16384, '响应头超过限额')
            # Preserve separate Set-Cookie fields, including cookies on error responses.
            cookies.extract_cookies(response, request)
            received = {}
            for key, value in fields:
                key = key.lower()
                received[key] = received[key] + ', ' + value if key in received else value
            require(received.get('content-encoding', 'identity').lower() == 'identity', '响应编码须为 identity')
            data = read_body(response, method, received)
            # A response-controlled identifier must not leak into the exported report.
            endpoint = re.sub(r'/accounts/[^/]+/access', '/accounts/{id}/access', path)
            endpoint = re.sub(r'(?<=id=)[^&]+', '{id}', endpoint)
            return Reply(response.status, received, data, round((started-epoch)*1000),
                         round((time.monotonic()-started)*1000), method + ' ' + endpoint)
    finally:
        connection.close()


class LocalJudge(Judge):
    def __init__(self, port, credentials, bootstrap, project=AUTO):
        super().__init__(port, project, *credentials, bootstrap_token=bootstrap)
        # As on the server, a new judge (including the restart stage) starts with no cookies.
        self.http = http.cookiejar.CookieJar()
        self.checkpoint = None

    async def request(self, client, method, path, token=None, payload=None, body=None, media='application/json', headers=None):
        if isinstance(payload, dict) and isinstance(payload.get('password'), str):
            self.secrets.add(payload['password'])
        if payload is not None:
            body = json.dumps(payload, ensure_ascii=False, separators=(',', ':'), allow_nan=False).encode()
        fields = {'Accept-Encoding': 'identity', 'Connection': 'close'}
        if body is not None and media is not None:
            fields['Content-Type'] = media
        if token:
            fields['Authorization'] = 'Bearer ' + token
        fields.update(headers or {})
        try:
            async with asyncio.timeout(6):
                return await asyncio.to_thread(exchange, self.base, method, path, fields, body,
                                               time.monotonic(), self.started, client)
        except (OSError, http.client.HTTPException, ValueError) as error:
            raise Uncertain(f'HTTP 请求中断（{type(error).__name__}）') from error

    def expect(self, response, *args, **kwargs):
        try:
            return super().expect(response, *args, **kwargs)
        finally:
            self.evidence[-1]['endpoint'] = response.endpoint

    async def case(self, identifier, run):
        result = await super().case(identifier, run)
        if identifier != PUBLIC_RESTART:
            show(result)
        return result


def show(case):
    key = case['id']
    detail = case.get('message', '')
    if case.get('dependency'):
        detail += ' ' + case['dependency']
    print(f"{case['status']:7} {key:4} {PUBLIC.get(key, '空库初始化与首次登录')}  {detail}", flush=True)


class LocalError(Exception):
    pass


def docker(*args, token=None):
    env = os.environ.copy()
    env.pop('COURSE_BOOTSTRAP_TOKEN', None)
    if token:
        env['COURSE_BOOTSTRAP_TOKEN'] = token
    try:
        result = subprocess.run(['docker', *args], env=env, capture_output=True,
                                encoding='utf-8', errors='replace', timeout=45, check=False)
    except FileNotFoundError as exc:
        raise LocalError('未找到 docker 命令。请启动 Docker，或使用 --port 连接本机服务。') from exc
    except subprocess.TimeoutExpired as exc:
        raise LocalError('Docker 操作超时，请检查本机 Docker 状态。') from exc
    if result.returncode:
        message = result.stderr.strip().splitlines()
        reason = message[-1][:300] if message else '请确认 Docker 已启动，镜像已保存在本机。'
        if token:
            reason = reason.replace(token, '[凭据]')
        raise LocalError(f'Docker {args[0]} 失败。{reason}')
    return result.stdout.strip()


def mount(volume, path, *, nocopy=False):
    fields = ['type=volume', 'src=' + volume, 'dst=' + path]
    if nocopy:
        fields.append('volume-nocopy')
    line = io.StringIO()
    csv.writer(line, lineterminator='\n').writerow(fields)
    return line.getvalue()[:-1]


class ImageService:
    def __init__(self, image, helper):
        self.image = image
        self.helper = helper
        self.token = secrets.token_urlsafe(32)
        self.run_id = 'lab5-' + secrets.token_hex(8)
        self.label = 'course.lab5.offline=' + self.run_id
        self.container = None
        self.volumes = {}
        self.cleanup_errors = []

    def prepare(self):
        config = json.loads(docker('image', 'inspect', self.image))[0]
        if config.get('Os') != 'linux':
            raise LocalError('请使用 Linux 容器镜像。')
        if config.get('Architecture') != 'amd64':
            print('提示：本机镜像架构与线上 linux/amd64 不同，请另行核对构建。')
        self.image = config['Id']
        paths = {'/data'}
        for path in config['Config'].get('Volumes') or {}:
            if not path.startswith('/') or posixpath.normpath('/' + path.lstrip('/')) == '/':
                raise LocalError('镜像 VOLUME 必须是根目录下的绝对路径。')
            paths.add(posixpath.normpath('/' + path.lstrip('/')))
        for index, path in enumerate(sorted(paths, key=lambda name: (name.count('/'), name))):
            name = f'{self.run_id}-v{index}'
            docker('volume', 'create', '--label', self.label, name)
            if docker('volume', 'inspect', '--format',
                      '{{index .Labels "course.lab5.offline"}}', name) != self.run_id:
                raise LocalError('卷标不匹配，已中止。')
            self.volumes[path] = name

    def stop(self):
        if self.container:
            docker('rm', '-f', self.container)
            self.container = None

    def start(self, restart=False):
        if restart:
            self.stop()
        else:
            self.prepare()
        mounts = [arg for path, name in self.volumes.items() for arg in ('--mount', mount(name, path))]
        self.container = docker('create', '--pull=never', '--name', self.run_id, '--label', self.label,
                                '--publish', '127.0.0.1::8080', '--memory=512m', '--memory-swap=512m',
                                '--cpus=0.75', '--pids-limit=128', '--no-healthcheck', '--restart=no',
                                *mounts, '--env', 'COURSE_BOOTSTRAP_TOKEN', self.image, token=self.token)
        if not restart:
            # Initialize only the newly created volume roots, after Docker populated the image data.
            roots = [f'/volumes/{idx}' for idx in range(len(self.volumes))]
            setup = [arg for name, root in zip(self.volumes.values(), roots)
                     for arg in ('--mount', mount(name, root, nocopy=True))]
            try:
                docker('run', '--rm', '--pull=never', '--network=none', '--user=0:0', '--label', self.label,
                       *setup, '--entrypoint', '/bin/chmod', self.helper or self.image, '1777', *roots)
            except LocalError as exc:
                raise LocalError('初始化数据卷失败。可用 --helper-image 指定本机带 /bin/chmod 的 Linux 镜像。' + str(exc)) from exc
        docker('start', self.container)
        mapping = docker('port', self.container, '8080/tcp')
        if not re.fullmatch(r'127\.0\.0\.1:\d+', mapping):
            raise LocalError('无法确认容器的本机端口映射，请检查镜像默认启动命令。')
        return int(mapping.rpartition(':')[2])

    def cleanup(self):
        try:
            self.stop()
        except LocalError as error:
            self.cleanup_errors.append(str(error))
        for name in self.volumes.values():
            try:
                docker('volume', 'rm', name)
            except LocalError as error:
                self.cleanup_errors.append(str(error))
        for error in self.cleanup_errors:
            print(f'请检查临时资源 {self.run_id}。{error}', file=sys.stderr)


class ManualService:
    def __init__(self, port, skip):
        self.port = port
        self.skip = skip
        self.token = os.getenv('COURSE_BOOTSTRAP_TOKEN')
        if not self.token and sys.stdin.isatty():
            self.token = getpass.getpass('请输入本地测试服务使用的 COURSE_BOOTSTRAP_TOKEN（不回显）: ')
        if not self.token or not re.fullmatch(r'[a-zA-Z0-9_-]{43}', self.token):
            raise LocalError('请为服务和评测器设置同一份 43 位 COURSE_BOOTSTRAP_TOKEN，生成方法见 README.md。')

    def start(self, restart=False):
        if restart:
            if self.skip:
                return None
            print('请删除并重建本次测试容器，复用原卷、初始化令牌和端口。')
            try:
                choice = input(f'重建完成后输入 YES 继续 {PUBLIC_RESTART}，直接回车跳过：')
            except EOFError:
                return None
            if choice.strip() != 'YES':
                return None
        return self.port

    def cleanup(self):
        pass


async def evaluate(service, seconds):
    credentials = ('judge_' + secrets.token_hex(10), secrets.token_urlsafe(30), secrets.token_hex(16))
    judge = LocalJudge(service.start(), credentials, service.token)
    print(f'等待 127.0.0.1:{judge.base} 就绪，最多 {seconds} 秒…', flush=True)
    setup = {'id': 'SET', 'status': 'PASS'}
    try:
        initialized = await judge.ready(seconds)
        require(not judge.readiness_violations, '就绪过程中出现不合规响应')
        require(not initialized, '服务已经初始化。请换用独立的空测试库，原数据不会被清空。')
        print('识别项目：' + NAMES[judge.project] + ' / ' + judge.project)
        await judge.initial_login(await judge.bootstrap_admin(initialized))
    except (Mismatch, Uncertain) as error:
        setup.update(status='FAIL' if isinstance(error, Mismatch) else 'REVIEW',
                     message=str(error) or '初始化失败')
    setup['steps'] = judge.evidence
    show(setup)
    report = {'package': PACKAGE, 'project': judge.project, 'setup': setup, 'cases': [],
              'mode': 'docker' if isinstance(service, ImageService) else 'manual'}
    if setup['status'] != 'PASS':
        return report
    cases = report['cases'] = await judge.public_cases()
    restart = cases[-1]
    if judge.checkpoint:
        print(f'准备 {PUBLIC_RESTART} 同卷重建…', flush=True)
        try:
            port = service.start(restart=True)
            if port is None:
                restart.update(status='SKIP', message='未确认重建，不能判定持久性。')
            else:
                other = LocalJudge(port, credentials, service.token, judge.project)
                restart = cases[-1] = await other.case(
                    PUBLIC_RESTART, lambda: other.public_restart(judge.checkpoint, seconds))
        except LocalError as error:
            restart.update(status='REVIEW', message='容器重建失败，请检查 Docker。')
            print(error, file=sys.stderr)
    show(restart)
    return report


def clean(report):
    # Allow-list diagnostics; omit checkpoints, credentials, actual accounts and request/response bodies.
    allowed = ('endpoint', 'step', 'expected', 'actual', 'expectedCode', 'actualCode', 'elapsedMs')
    for case in [report['setup'], *report['cases']]:
        case['title'] = PUBLIC.get(case['id'], '空库初始化与首次登录')
        case['steps'] = [{k: step[k] for k in allowed if k in step} for step in case['steps']]
    report['passed'] = sum(case['status'] == 'PASS' for case in report['cases'])
    report['total'] = len(PUBLIC)
    return report


def render(report):
    project = NAMES.get(report['project'], '项目未识别')
    parts = ['''<!doctype html><html lang="zh-CN"><meta charset="utf-8">
<meta name="viewport" content="width=device-width, initial-scale=1">
<title>实验五 · 公开自测报告</title><style>
body{max-width:1024px;margin:36px auto;padding:0 18px;background:#f5f8fc;color:#152d46;font:16px/1.65 system-ui}
h1{line-height:1.25}h1 span{color:#155c99}small{color:#4b6582}details{margin:9px 0;background:white;
border:1px solid #d6e1ed;border-radius:8px;overflow:hidden}summary{cursor:pointer;padding:14px}
b{color:#116949;margin-right:10px}details:not(.PASS) b{color:#a13b20}p{margin:0 14px 12px}
table{border-collapse:collapse;width:100%;font-size:14px}td,th{padding:9px;text-align:left;border-top:1px solid #dee5ee}
code{font-size:12px;overflow-wrap:anywhere}th{background:#ebf2fa}div{overflow:auto}.err{background:#fff2ec}
@media print{details{break-inside:avoid}}</style>''',
             f"<small>软件工程 · 实验五 / {escape(report['package'])}</small>",
             f"<h1>{escape(project)} · 公开自测 <span>{report['passed']} / {report['total']}</span></h1>",
             '点击组名查看请求路径和预期结果。红色状态需排查或补测。']
    if report['mode'] == 'manual':
        parts.append(f'连接本机服务，{PUBLIC_RESTART} 依赖操作者确认重建。')
    for case in [report['setup'], *report['cases']]:
        status = case['status']
        opened = ' open' if status != 'PASS' else ''
        parts.append(f'<details class="{status}"{opened}><summary><b>{status}</b>'
                     f"{case['id']} · {escape(case['title'])} · {len(case['steps'])} 步</summary>")
        if case.get('message'):
            parts.append('<p>' + escape(case['message'] + ' ' + case.get('dependency', '')) + '</p>')
        if case['steps']:
            parts.append('<div><table><tr><th>操作</th><th>预期</th><th>实际</th><th>耗时</th></tr>')
            for step in case['steps']:
                target = f"{step['expected']} {step.get('expectedCode', '')}"
                actual = f"{step['actual']} {step.get('actualCode', '')}"
                style = ' class="err"' if target != actual else ''
                parts.append(f"<tr{style}><td>{escape(step['step'])}<br><code>{escape(step['endpoint'])}</code></td>"
                             f"<td>{escape(target)}</td><td>{escape(actual)}</td><td>{step['elapsedMs']} ms</td></tr>")
            parts.append('</table></div>')
        parts.append('</details>')
    return '\n'.join(parts) + '</html>'


def main():
    parser = argparse.ArgumentParser(description='实验五离线自测，仅对独立空库执行公开样例。')
    mode = parser.add_mutually_exclusive_group(required=True)
    mode.add_argument('--image', metavar='TAG', help='自动启动并重建本机已有的 Docker 镜像')
    mode.add_argument('--port', type=int, metavar='PORT', help='连接本机已启动的空库服务，例如 8080')
    parser.add_argument('--helper-image', help='已有的卷初始化镜像，默认使用待测镜像')
    parser.add_argument('--skip-restart', action='store_true', help=f'本机端口模式下跳过 {PUBLIC_RESTART}，结果记为未完成')
    parser.add_argument('--ready-seconds', type=int, default=60, help='每次等待就绪的秒数，默认 60')
    parser.add_argument('--report', type=Path, default=Path('lab5-report.html'), help='HTML 报告路径')
    parser.add_argument('--json', type=Path, metavar='FILE', help='另存 JSON 报告')
    args = parser.parse_args()
    if args.port is not None and not 1 <= args.port <= 65535:
        parser.error('端口范围为 1 到 65535')
    if args.ready_seconds < 1 or args.ready_seconds > 600:
        parser.error('就绪时限须在 1 到 600 秒内')
    if args.skip_restart and args.image or args.helper_image and not args.image:
        parser.error('--skip-restart 只用于 --port，--helper-image 只用于 --image')
    for tag in (args.image, args.helper_image):
        if tag is not None and (not tag or tag.startswith('-') or any(c.isspace() for c in tag)):
            parser.error('请填写本地镜像名称和标签，例如 lab5:local')
    if args.report.suffix.lower() != '.html' or (args.json and args.json.suffix.lower() != '.json'):
        parser.error('报告文件名分别使用 .html 和 .json 扩展名')
    if args.json and args.json.resolve() == Path(__file__).with_name('images.json').resolve():
        parser.error('请将报告与镜像清单分开保存')
    service = ImageService(args.image, args.helper_image) if args.image else ManualService(args.port, args.skip_restart)
    print('实验五 · 离线公开评测  ' + PACKAGE)
    try:
        report = clean(asyncio.run(evaluate(service, args.ready_seconds)))
    finally:
        service.cleanup()
    args.report.write_text(render(report), encoding='utf-8')
    print(f"公开样例通过 {report['passed']}/{report['total']}，报告已保存至 {args.report.resolve()}")
    if args.json:
        args.json.write_text(json.dumps(report, ensure_ascii=False, indent=2), encoding='utf-8')
    if isinstance(service, ImageService) and service.cleanup_errors:
        return 2
    if report['passed'] == report['total']:
        return 0
    if report['passed'] == report['total'] - 1 and report['cases'][-1]['status'] == 'SKIP':
        return 3
    return 1


if __name__ == '__main__':
    try:
        sys.exit(main())
    except KeyboardInterrupt:
        sys.exit('已取消自测。')
    except (LocalError, OSError) as error:
        print('无法完成自测。' + str(error), file=sys.stderr)
        sys.exit(2)
