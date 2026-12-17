"""Generated from the course public test suite. Python 3.11+."""
import asyncio
import json
import random
import re
import time


PACKAGE = 'common-v1+061be47f66fb9a393354'

VERSION = 'common-v1'

AUTO = 'auto'  # Pending a valid ready response, never a gradable project.

PROJECTS = {
    'ledger': ('member', 'admin'),
    'market': ('buyer', 'seller', 'admin'),
    'food': ('customer', 'merchant', 'courier', 'admin'),
    'hotel': ('customer', 'hotel_staff', 'admin'),
    'events': ('participant', 'organizer', 'checker', 'admin'),
}

NAMES = {'ledger': '多人共享记账', 'market': '二手交易', 'food': '外卖点餐与配送',
         'hotel': '酒店预订', 'events': '活动票务与报名'}

USERNAME = re.compile(r'[a-z][a-z0-9_.-]{2,31}')

ACCOUNT_ID = re.compile(r'[A-Za-z0-9][A-Za-z0-9_-]{0,63}')

TOKEN = re.compile(r'[A-Za-z0-9._~-]{16,512}')

ADMIN_NAME = '课程业务管理员'

def scalar_text(value, minimum, maximum):
    return (isinstance(value, str) and minimum <= len(value) <= maximum
            and not re.search(r'[\ud800-\udfff]', value))

def display_name(value):
    return scalar_text(value, 1, 80) and value.strip(' ') and not re.search(r'[\x00-\x1f\x7f]', value)

ERRORS = {400: 'INVALID_JSON', 403: 'FORBIDDEN', 404: 'NOT_FOUND', 409: 'USERNAME_TAKEN',
          415: 'UNSUPPORTED_MEDIA_TYPE', 422: 'INVALID_REQUEST', 503: 'NOT_READY'}

BOOTSTRAP = '/v1/bootstrap'

class Mismatch(Exception):
    pass

class Uncertain(Exception):
    pass

class Blocked(Exception):
    def __init__(self, dependency):
        self.dependency = dependency

def require(condition, message):
    if not condition:
        raise Mismatch(message)

def unique(pairs):
    obj = dict(pairs)
    if len(obj) != len(pairs):
        raise ValueError('duplicate property')
    return obj

def invalid_constant(_):
    raise ValueError('non-JSON constant')

PUBLIC_RESTART = 'P5'

PUBLIC = {
    'P0': '管理员错密与复登',
    'P1': '创建账号与登录',
    'P2': '查看账号与授权',
    'P3': '新增与查询记录',
    'P4': '修改与删除记录',
    PUBLIC_RESTART: '同卷重建与读回',
}

class Judge:

    def __init__(self, base, project, username, password, seed, *, bootstrap_token):
        self.base = base
        self.project = None if project == AUTO else project
        self.detected = False
        self.seen_items = set()
        self.admin_username = username
        self.admin_password = password
        self.bootstrap_token = bootstrap_token
        if self.project:
            self.default = PROJECTS[self.project][0]
        self.random = random.Random(seed)
        self.started = time.monotonic()
        self.evidence = []
        self.tokens = {}
        self.secrets = {password, bootstrap_token}
        self.admin = None
        self.admin_token = None
        self.pre_cases = {}
        self.bootstrap_created = None
        self.credential_canaries = []
        self.long_session = None
        self.readiness_violations = []
        self.security_data = {}
        self.audit_accounts = []

    def username(self, prefix='trial'):
        return f'{prefix}_{self.random.getrandbits(64):016x}'

    def password(self):
        return 'P+ ' + self.username('key') + ' 🚀 '

    def protect(self, text):
        for secret, alias in self.tokens.items():
            text = text.replace(secret, alias)
        for secret in sorted(self.secrets, key=len, reverse=True):
            if secret:
                text = text.replace(secret, '[凭据]')
        return text

    def expect(self, response, status, label, code=None, protected=False):
        compact = getattr(self, 'compact_evidence', False)
        evidence = {'step': label, 'expected': status, 'actual': response.status}
        if not compact:
            evidence.update(startedMs=response.started, elapsedMs=response.elapsed)
            if code:
                evidence['expectedCode'] = code
        self.evidence.append(evidence)
        if response.status == 204 and status == 204:
            require(not response.body and response.headers.get('content-length', '0') == '0'
                    and 'transfer-encoding' not in response.headers, f'{label}应返回空正文')
            return None
        data = None
        if response.headers.get('content-type', '').split(';')[0].strip().lower() == 'application/json':
            try:
                data = json.loads(response.body.decode('utf-8'), object_pairs_hook=unique, parse_constant=invalid_constant)
            except (UnicodeError, ValueError, RecursionError):
                pass
        strings = list(response.headers.values())
        pending = [data]
        while pending:
            value = pending.pop()
            if isinstance(value, str):
                strings.append(value)
            elif isinstance(value, dict):
                pending.extend(value.keys())
                pending.extend(value.values())
            elif isinstance(value, list):
                pending.extend(value)
        if data is None:
            strings.append(response.body.decode('utf-8', errors='replace'))
        for secret in self.secrets | self.tokens.keys():
            if secret and len(secret) >= 8 and any(secret in value for value in strings):
                # Known tokens in login replies are checked for reuse by login().
                if status != 200 or label not in ('登录', '不同标量密码尝试') or secret not in self.tokens:
                    raise Mismatch(f'{label}响应包含凭据')
        if not compact and isinstance(data, dict) and isinstance(data.get('code'), str):
            known = {*ERRORS.values(), 'INVALID_CREDENTIALS', 'UNAUTHENTICATED', 'NOT_INITIALIZED', 'ALREADY_INITIALIZED'}
            evidence['actualCode'] = data['code'] if data['code'] in known else '其他机器码'
        require(response.status == status, f'{label}预期 HTTP {status}，实际 {response.status}')
        # 413 is not a contract-declared response; a request-body size rejection may use
        # an empty or plain-text body as well as JSON.
        if response.status != 413:
            require(isinstance(data, dict), f'{label}的响应须为 UTF-8 JSON 对象')
        # Error bodies are graded by HTTP status (with challenge headers below); individual
        # code/message fields or exact key sets are recorded as evidence but not required.
        if status == 401 and protected:
            require(response.headers.get('www-authenticate') == 'Bearer', f'{label}缺少 WWW-Authenticate: Bearer')
        if status == 401 and not protected:
            require(response.headers.get('www-authenticate', '').strip(), f'{label}缺少 WWW-Authenticate 登录挑战')
        return data

    async def call(self, method, path, status, label, *, token=None, payload=None, body=None, media='application/json', code=None, headers=None):
        response = await self.request(self.http, method, path, token, payload, body, media, headers)
        protected = path.partition('?')[0] == '/v1/item' or path in ('/v1/me', '/v1/auth/logout', BOOTSTRAP) or method == 'PUT' or (method == 'GET' and path == '/v1/accounts')
        if status == 401:
            code = 'UNAUTHENTICATED' if protected else 'INVALID_CREDENTIALS'
        return self.expect(response, status, label, code or ERRORS.get(status), protected)

    def account(self, data, expected=None):
        require(isinstance(data, dict) and data.keys() == {'id', 'username', 'displayName', 'role', 'status'}, '账号必须恰好包含五个规定字段')
        require(isinstance(data['id'], str) and ACCOUNT_ID.fullmatch(data['id']), '账号 ID 格式不符')
        require(isinstance(data['username'], str) and USERNAME.fullmatch(data['username']), '用户名格式不符')
        require(display_name(data['displayName']), '显示名格式不符')
        require(isinstance(data['role'], str) and data['role'] and data['status'] in ('active', 'disabled'), '账号角色或状态不符')
        if expected:
            for key, value in expected.items():
                require(data[key] == value, f'账号 {key} 与预期不符')
        return data

    async def ready(self, timeout):
        deadline = time.monotonic() + timeout
        last = '未连通'
        while time.monotonic() < deadline:
            try:
                async with asyncio.timeout(deadline - time.monotonic()):
                    response = await self.request(self.http, 'GET', '/v1/ready')
                self.evidence.clear()
                if response.status == 503:
                    self.expect(response, 503, '等待就绪', 'NOT_READY')
                    last = '服务仍返回 NOT_READY'
                else:
                    data = self.expect(response, 200, '就绪')
                    return self.ready_state(data)
            except Mismatch as error:
                last = str(error)
                if last not in self.readiness_violations and len(self.readiness_violations) < 8:
                    self.readiness_violations.append(last)
            except (Uncertain, TimeoutError) as error:
                last = str(error)
            await asyncio.sleep(min(.25, max(0, deadline - time.monotonic())))
        raise Mismatch(last)

    def ready_state(self, data):
        require(data.keys() == {'ready', 'contract', 'project', 'initialized'} and data['ready'] is True
                and data['contract'] == VERSION and isinstance(data['project'], str) and data['project'] in PROJECTS
                and isinstance(data['initialized'], bool), '就绪须返回 ready、contract、合法 project 和布尔值 initialized')
        require(self.project in (None, data['project']), '同次评测中 project 发生变化')
        self.project = data['project']
        self.detected = True
        self.default = PROJECTS[self.project][0]
        return data['initialized']

    async def confirm_initialized(self):
        state = await self.call('GET', '/v1/ready', 200, '确认初始化已完成')
        require(self.ready_state(state), '初始化完成后 initialized 应为 true')

    async def bootstrap_admin(self, initialized):
        require(initialized is False, '空数据区启动后应尚未创建账号')
        credentials = {'username': self.admin_username, 'password': self.admin_password}
        result = await self.call('POST', BOOTSTRAP, 201, '通过 API 创建初始管理员',
                                 token=self.bootstrap_token, payload=credentials)
        account = self.account(result, {'username': self.admin_username, 'role': 'admin',
                                        'displayName': ADMIN_NAME, 'status': 'active'})
        await self.confirm_initialized()
        return account

    async def login(self, username, password, expected=None, *, status=200, label='登录'):
        self.secrets.add(password)
        data = await self.call('POST', '/v1/auth/login', status, label,
                               payload={'username': username, 'password': password})
        if status != 200:
            return None
        value = data.get('accessToken')
        require(data.keys() == {'accessToken', 'tokenType', 'user'} and data['tokenType'] == 'Bearer'
                and isinstance(value, str) and TOKEN.fullmatch(value), '登录令牌或响应字段不符')
        require(value not in self.tokens, '独立登录签发了重复令牌')
        self.tokens[value] = f'会话 {len(self.tokens)+1}'
        return value, self.account(data['user'], dict(expected or {}, username=username, status='active'))

    async def me(self, token, expected=None, *, status=200, label='读取身份'):
        data = await self.call('GET', '/v1/me', status, label, token=token)
        if status == 200:
            self.account(data, expected)

    async def initial_login(self, expected=None):
        token, account = await self.login(self.admin_username, self.admin_password,
                                          expected or {'role': 'admin', 'displayName': ADMIN_NAME})
        await self.me(token, account)
        self.admin, self.admin_token = account, token

    async def register(self, username, password, display=None):
        self.secrets.add(password)
        payload = {'username': username, 'password': password}
        if display is not None:
            payload['displayName'] = display
        data = await self.call('POST', '/v1/accounts', 201, '注册', payload=payload)
        return self.account(data, {'username': username, 'displayName': username if display is None else display,
                                   'role': self.default, 'status': 'active'})

    async def listing(self, token=None):
        if token is None:
            token = self.admin_token
        data = await self.call('GET', '/v1/accounts', 200, '管理列表', token=token)
        require(data.keys() == {'items'} and isinstance(data['items'], list), '列表应只包含 items 数组')
        rows = [self.account(row) for row in data['items']]
        ids = [row['id'] for row in rows]
        require(ids == sorted(set(ids)), '账号 ID 必须唯一，且按 ASCII 升序排列')
        require(len({row['username'] for row in rows}) == len(rows), '列表存在重复用户名')
        return {row['id']: row for row in rows}

    def observe(self, rows, expected):
        require(rows.get(expected['id']) == expected, '管理列表未读回预期账号')
        if self.evidence and not getattr(self, 'compact_evidence', False):
            self.evidence[-1]['observedAccount'] = {key: self.protect(value) for key, value in expected.items()}

    async def change(self, account, role, state, *, token=None, status=200):
        token = self.admin_token if token is None else token
        data = await self.call('PUT', f"/v1/accounts/{account['id']}/access", status, '更新账号权限',
                               token=token, payload={'role': role, 'status': state})
        if status == 200:
            return self.account(data, dict(account, role=role, status=state))

    async def case(self, identifier, run):
        self.evidence = []
        result = {'id': identifier, 'status': 'PASS', 'steps': self.evidence}
        try:
            async with asyncio.timeout(150 if identifier.startswith('A5.') else 90):
                await run()
        except Mismatch as error:
            result.update(status='FAIL', message=str(error))
        except Blocked as error:
            result.update(status='BLOCKED', dependency=error.dependency, message='前置场景未通过')
        except (Uncertain, TimeoutError) as error:
            result.update(status='REVIEW', message=str(error) or '场景超出时限，需复核')
        return result

    @staticmethod
    def item_id(data):
        identifier = data.get('id') if isinstance(data, dict) else None
        require(isinstance(identifier, str) and ACCOUNT_ID.fullmatch(identifier), '业务记录 id 格式不符')
        return identifier

    @staticmethod
    def item_value(data):
        value = data.get('value')
        require(type(value) in (int, float) and 0 <= value <= 1_000_000 and value == int(value),
                '业务记录 value 必须是 0 至 1000000 的整数金额')
        return int(value)

    async def items(self, expected=None, *, token=None):
        data = await self.call('GET', '/v1/item', 200, '读取业务列表', token=token or self.admin_token)
        require(isinstance(data.get('items'), list), '业务列表缺少 items 数组')
        rows = {}
        for item in data['items']:
            identifier = self.item_id(item)
            require(identifier not in rows, '业务列表包含重复 ID')
            rows[identifier] = self.item_value(item)
        if expected is not None:
            require(rows == expected, '业务列表中的 ID、金额或记录数量与预期不符')
        self.seen_items.update(rows)
        return rows

    async def add_item(self, value):
        data = await self.call('POST', '/v1/item', 201, f'新增 {value} 分记录',
                               token=self.admin_token, payload={'value': value})
        key = self.item_id(data)
        require(key not in self.seen_items, '新增记录复用了已有或已删除的 ID')
        self.seen_items.add(key)
        return key

    async def check_item(self, key, value, *, token=None, patch=False):
        method = 'PATCH' if patch else 'GET'
        data = await self.call(method, '/v1/item?id=' + key, 200, '修改业务金额' if patch else '查询业务详情',
                               token=token or self.admin_token, payload={'value': value} if patch else None)
        require(self.item_id(data) == key and self.item_value(data) == value, '记录 ID 或金额未按预期读回')

    async def remove_item(self, key):
        await self.call('DELETE', '/v1/item?id=' + key, 204, '删除业务记录', token=self.admin_token)

    async def public_cases(self):
        # The account and item examples are independent after initial admin login.
        async def relogin():
            await self.login(self.admin_username, self.password(), status=401, label='管理员错密')
            token, account = await self.login(self.admin_username, self.admin_password, self.admin)
            await self.me(token, account, label='正确凭据复登')
            self.admin_token = token

        async def register():
            nonlocal account, password
            password = self.password()
            account = await self.register(self.username(), password)
            token, _ = await self.login(account['username'], password, account)
            await self.me(token, account)
            await self.call('POST', '/v1/auth/logout', 204, '普通账号登出', token=token)

        async def grant():
            self.observe(await self.listing(), account)
            updated = await self.change(account, 'admin', 'active')
            await self.login(account['username'], password, updated, label='重新登录确认管理员角色')

        async def create():
            nonlocal first, second
            first = await self.add_item(990)
            second = await self.add_item(350)
            await self.items({first: 990, second: 350})
            await self.check_item(first, 990)

        async def modify():
            await self.check_item(first, 1200, patch=True)
            await self.check_item(first, 1200)
            await self.remove_item(second)
            await self.items({first: 1200})

        async def prepare():
            self.checkpoint = {'admin': self.admin, 'items': {first: 1200}}

        account = password = first = second = None
        methods = {'P0': relogin, 'P1': register, 'P2': grant, 'P3': create, 'P4': modify, PUBLIC_RESTART: prepare}
        dependencies = {'P2': 'P1', 'P4': 'P3', PUBLIC_RESTART: 'P4'}
        results = {}
        for key in PUBLIC:
            async def run_step():
                dependency = dependencies.get(key)
                if dependency and results[dependency]['status'] != 'PASS':
                    raise Blocked(dependency)
                await methods[key]()
            results[key] = await self.case(key, run_step)
        return list(results.values())

    async def public_restart(self, checkpoint, ready_seconds):
        require(await self.ready(ready_seconds), '同卷重建后 initialized 应为 true')
        require(not self.readiness_violations, '重建就绪过程中出现不合规响应')
        await self.initial_login(checkpoint['admin'])
        await self.items(checkpoint['items'])
