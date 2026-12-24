/**
 * Real Nhost Hasura GraphQL Adapter (Server-Side Only)
 *
 * Uses Hasura GraphQL (`/v1/graphql`) with server-only `x-hasura-admin-secret`
 * (NEVER exposed to clients or APK). Strictly validates table/column identifiers
 * and passes all user values through GraphQL query variables to prevent injection.
 */

const SAFE_IDENT = /^[a-zA-Z_][a-zA-Z0-9_]*$/;

export function resolveNhostEndpoints({ subdomain = '', region = '', graphqlUrl = '', storageUrl = '', authUrl = '' } = {}) {
  const sub = String(subdomain || '').trim();
  const reg = String(region || '').trim();
  const isPlaceholder = (v) => !v || /YOUR_NHOST_|YOUR_SUBDOMAIN|YOUR_REGION/i.test(String(v));
  const cleanSub = isPlaceholder(sub) ? '' : sub;
  const cleanReg = isPlaceholder(reg) ? '' : reg;
  const resolvedGraphql = String(graphqlUrl || '').trim().replace(/\/+$/, '') ||
    (cleanSub && cleanReg ? `https://${cleanSub}.hasura.${cleanReg}.nhost.run/v1/graphql` : '');
  const resolvedStorage = String(storageUrl || '').trim().replace(/\/+$/, '') ||
    (cleanSub && cleanReg ? `https://${cleanSub}.storage.${cleanReg}.nhost.run/v1` : '');
  const resolvedAuth = String(authUrl || '').trim().replace(/\/+$/, '') ||
    (cleanSub && cleanReg ? `https://${cleanSub}.auth.${cleanReg}.nhost.run/v1` : '');
  return {
    graphqlUrl: /^https:\/\//i.test(resolvedGraphql) ? resolvedGraphql : '',
    storageUrl: /^https:\/\//i.test(resolvedStorage) ? resolvedStorage : '',
    authUrl: /^https:\/\//i.test(resolvedAuth) ? resolvedAuth : '',
    subdomain: cleanSub,
    region: cleanReg,
  };
}

function assertIdent(name, kind = 'identifier') {
  const s = String(name || '').trim();
  if (!SAFE_IDENT.test(s)) {
    throw new Error(`Invalid SQL/GraphQL ${kind}: ${s.slice(0, 40)}`);
  }
  return s;
}

function parseSelectColumns(rawSelect) {
  const s = String(rawSelect || '*').trim();
  if (!s || s === '*') return null; // caller falls back to introspection or known column list
  const cols = [];
  for (const part of s.split(',')) {
    const clean = part.trim().split('(')[0].split(':')[0].trim();
    if (!clean || clean === '*') continue;
    if (SAFE_IDENT.test(clean)) cols.push(clean);
  }
  return cols.length ? Array.from(new Set(cols)) : null;
}

function buildWhereClause(filters) {
  const clauses = [];
  for (const f of filters) {
    if (f.type === 'and_or') {
      clauses.push(f.expr);
      continue;
    }
    const col = assertIdent(f.column, 'column');
    const opMap = {
      eq: { _eq: f.value },
      neq: { _neq: f.value },
      gt: { _gt: f.value },
      gte: { _gte: f.value },
      lt: { _lt: f.value },
      lte: { _lte: f.value },
      in: { _in: Array.isArray(f.value) ? f.value : [f.value] },
      is: f.value === null ? { _is_null: true } : { _eq: f.value },
      ilike: { _ilike: String(f.value ?? '') },
      like: { _like: String(f.value ?? '') },
    };
    const cond = f.negate ? { _not: opMap[f.op] || { _eq: f.value } } : (opMap[f.op] || { _eq: f.value });
    clauses.push({ [col]: cond });
  }
  if (clauses.length === 0) return {};
  if (clauses.length === 1) return clauses[0];
  return { _and: clauses };
}

function parseOrExpression(expr) {
  const parts = String(expr || '').split(',').map((s) => s.trim()).filter(Boolean);
  const orList = [];
  for (const part of parts) {
    const firstDot = part.indexOf('.');
    const secondDot = firstDot === -1 ? -1 : part.indexOf('.', firstDot + 1);
    if (firstDot === -1 || secondDot === -1) continue;
    const col = part.slice(0, firstDot).trim();
    const op = part.slice(firstDot + 1, secondDot).trim().toLowerCase();
    const val = part.slice(secondDot + 1).trim();
    if (!SAFE_IDENT.test(col)) continue;
    if (op === 'eq') orList.push({ [col]: { _eq: val } });
    else if (op === 'ilike') orList.push({ [col]: { _ilike: val } });
    else if (op === 'like') orList.push({ [col]: { _like: val } });
  }
  return orList.length ? { _or: orList } : null;
}

export function createNhostGraphqlClient({
  graphqlUrl,
  adminSecret,
  timeoutMs = 12000,
  fetchImpl = globalThis.fetch,
  rpcHandler = null,
}) {
  if (!graphqlUrl || !adminSecret) {
    throw new Error('graphqlUrl and adminSecret are required for Nhost GraphQL client.');
  }
  const tableColumnsCache = new Map();

  async function runGraphql(query, variables = {}) {
    const ctrl = new AbortController();
    const timer = setTimeout(() => ctrl.abort(), timeoutMs);
    try {
      const res = await fetchImpl(graphqlUrl, {
        method: 'POST',
        headers: {
          'Content-Type': 'application/json',
          Accept: 'application/json',
          'x-hasura-admin-secret': adminSecret,
        },
        body: JSON.stringify({ query, variables }),
        signal: ctrl.signal,
      });
      const text = await res.text();
      let payload = null;
      try {
        payload = text ? JSON.parse(text) : null;
      } catch {
        payload = null;
      }
      if (!res.ok) {
        return {
          data: null,
          error: {
            code: res.status === 401 || res.status === 403 ? 'NHOST_AUTH_FAILED' : `HTTP_${res.status}`,
            message: payload?.error || payload?.message || `Hasura GraphQL HTTP ${res.status}`,
          },
        };
      }
      if (Array.isArray(payload?.errors) && payload.errors.length > 0) {
        const first = payload.errors[0];
        return {
          data: null,
          error: {
            code: String(first?.extensions?.code || 'GRAPHQL_ERROR'),
            message: String(first?.message || 'Hasura GraphQL query failed'),
          },
        };
      }
      return { data: payload?.data || null, error: null };
    } catch (err) {
      const isTimeout = err?.name === 'AbortError' || err?.name === 'TimeoutError';
      return {
        data: null,
        error: {
          code: isTimeout ? 'DATABASE_TIMEOUT' : 'DATABASE_NETWORK_ERROR',
          message: isTimeout ? `Nhost GraphQL timed out after ${timeoutMs}ms.` : (err?.message || 'Network error contacting Nhost GraphQL.'),
        },
      };
    } finally {
      clearTimeout(timer);
    }
  }

  async function getTableColumns(table) {
    if (tableColumnsCache.has(table)) return tableColumnsCache.get(table);
    const { data, error } = await runGraphql(
      `query IntrospectCols($name: String!) { __type(name: $name) { fields { name type { kind ofType { kind } } } } }`,
      { name: table },
    );
    if (error || !data?.__type?.fields) return ['id'];
    const scalarCols = data.__type.fields
      .filter((f) => {
        const kind = f.type?.kind === 'NON_NULL' ? f.type?.ofType?.kind : f.type?.kind;
        return kind === 'SCALAR' || kind === 'ENUM';
      })
      .map((f) => f.name)
      .filter((name) => SAFE_IDENT.test(name));
    const cols = scalarCols.length ? scalarCols : ['id'];
    tableColumnsCache.set(table, cols);
    return cols;
  }

  function createQueryBuilder(rawTable) {
    const table = assertIdent(rawTable, 'table');
    const state = {
      action: 'select',
      selectCols: null,
      payload: null,
      onConflict: null,
      filters: [],
      orders: [],
      limitVal: null,
      offsetVal: null,
      expectSingle: false,
      expectMaybeSingle: false,
      wantCount: false,
      returning: false,
    };

    const qb = {
      select(cols = '*', opts = {}) {
        state.selectCols = parseSelectColumns(cols);
        if (opts && opts.count) state.wantCount = true;
        if (state.action !== 'select') state.returning = true;
        return qb;
      },
      insert(payload) { state.action = 'insert'; state.payload = payload; return qb; },
      update(payload) { state.action = 'update'; state.payload = payload; return qb; },
      upsert(payload, opts = {}) {
        state.action = 'upsert';
        state.payload = payload;
        state.onConflict = opts?.onConflict || null;
        return qb;
      },
      delete() { state.action = 'delete'; return qb; },
      eq(column, value) { state.filters.push({ column: assertIdent(column, 'column'), op: 'eq', value }); return qb; },
      neq(column, value) { state.filters.push({ column: assertIdent(column, 'column'), op: 'neq', value }); return qb; },
      gt(column, value) { state.filters.push({ column: assertIdent(column, 'column'), op: 'gt', value }); return qb; },
      gte(column, value) { state.filters.push({ column: assertIdent(column, 'column'), op: 'gte', value }); return qb; },
      lt(column, value) { state.filters.push({ column: assertIdent(column, 'column'), op: 'lt', value }); return qb; },
      lte(column, value) { state.filters.push({ column: assertIdent(column, 'column'), op: 'lte', value }); return qb; },
      in(column, value) { state.filters.push({ column: assertIdent(column, 'column'), op: 'in', value }); return qb; },
      is(column, value) { state.filters.push({ column: assertIdent(column, 'column'), op: 'is', value }); return qb; },
      ilike(column, value) { state.filters.push({ column: assertIdent(column, 'column'), op: 'ilike', value }); return qb; },
      like(column, value) { state.filters.push({ column: assertIdent(column, 'column'), op: 'like', value }); return qb; },
      not(column, op, value) { state.filters.push({ column: assertIdent(column, 'column'), op, value, negate: true }); return qb; },
      or(expr) {
        const parsed = parseOrExpression(expr);
        if (parsed) state.filters.push({ type: 'and_or', expr: parsed });
        return qb;
      },
      order(column, { ascending = true } = {}) {
        const col = assertIdent(column, 'column');
        state.orders.push({ [col]: ascending ? 'asc' : 'desc' });
        return qb;
      },
      limit(n) { state.limitVal = Math.max(0, Number(n) || 0); return qb; },
      range(from, to) {
        const start = Math.max(0, Number(from) || 0);
        const end = Math.max(start, Number(to) || start);
        state.offsetVal = start;
        state.limitVal = end - start + 1;
        return qb;
      },
      single() { state.expectSingle = true; return qb; },
      maybeSingle() { state.expectMaybeSingle = true; return qb; },
      async execute() {
        const cols = state.selectCols || await getTableColumns(table);
        const colSelection = cols.join(' ');
        const where = buildWhereClause(state.filters);

        if (state.action === 'select') {
          const countBlock = state.wantCount
            ? `${table}_aggregate(where: $where) { aggregate { count } }`
            : '';
          const query = `query SelectRows($where: ${table}_bool_exp!, $orderBy: [${table}_order_by!], $limit: Int, $offset: Int) {
            rows: ${table}(where: $where, order_by: $orderBy, limit: $limit, offset: $offset) { ${colSelection} }
            ${countBlock}
          }`;
          const { data, error } = await runGraphql(query, {
            where,
            orderBy: state.orders.length ? state.orders : null,
            limit: state.limitVal,
            offset: state.offsetVal,
          });
          if (error) return { data: null, error, count: 0 };
          const rows = Array.isArray(data?.rows) ? data.rows : [];
          const count = state.wantCount ? Number(data?.[`${table}_aggregate`]?.aggregate?.count ?? rows.length) : rows.length;
          if (state.expectSingle) {
            return rows.length > 0
              ? { data: rows[0], error: null, count: 1 }
              : { data: null, error: { code: 'PGRST116', message: 'Record not found.' }, count: 0 };
          }
          if (state.expectMaybeSingle) return { data: rows[0] ?? null, error: null, count: rows.length };
          return { data: rows, error: null, count };
        }

        if (state.action === 'insert' || state.action === 'upsert') {
          const objects = Array.isArray(state.payload) ? state.payload : [state.payload || {}];
          const updateCols = state.action === 'upsert'
            ? Object.keys(objects[0] || {}).filter((k) => SAFE_IDENT.test(k) && k !== 'id')
            : [];
          const onConflictArg = state.action === 'upsert' && state.onConflict && SAFE_IDENT.test(state.onConflict)
            ? `, on_conflict: { constraint: ${table}_${state.onConflict}_key, update_columns: [${updateCols.join(', ')}] }`
            : '';
          const query = `mutation InsertRows($objects: [${table}_insert_input!]!) {
            res: insert_${table}(objects: $objects${onConflictArg}) { returning { ${colSelection} } affected_rows }
          }`;
          const { data, error } = await runGraphql(query, { objects });
          if (error) return { data: null, error, count: 0 };
          const rows = Array.isArray(data?.res?.returning) ? data.res.returning : [];
          if (state.expectSingle || state.expectMaybeSingle || !Array.isArray(state.payload)) {
            return { data: rows[0] ?? null, error: null, count: rows.length };
          }
          return { data: rows, error: null, count: rows.length };
        }

        if (state.action === 'update') {
          const query = `mutation UpdateRows($where: ${table}_bool_exp!, $set: ${table}_set_input!) {
            res: update_${table}(where: $where, _set: $set) { returning { ${colSelection} } affected_rows }
          }`;
          const { data, error } = await runGraphql(query, { where, set: state.payload || {} });
          if (error) return { data: null, error, count: 0 };
          const rows = Array.isArray(data?.res?.returning) ? data.res.returning : [];
          if (state.expectSingle || state.expectMaybeSingle) {
            return { data: rows[0] ?? null, error: null, count: rows.length };
          }
          return { data: rows, error: null, count: rows.length };
        }

        if (state.action === 'delete') {
          const query = `mutation DeleteRows($where: ${table}_bool_exp!) {
            res: delete_${table}(where: $where) { returning { ${colSelection} } affected_rows }
          }`;
          const { data, error } = await runGraphql(query, { where });
          if (error) return { data: null, error, count: 0 };
          const rows = Array.isArray(data?.res?.returning) ? data.res.returning : [];
          return { data: rows, error: null, count: rows.length };
        }

        return { data: null, error: { code: 'INVALID_ACTION', message: 'Unsupported query action.' }, count: 0 };
      },
      then(resolve, reject) {
        return qb.execute().then(resolve, reject);
      },
    };
    return qb;
  }

  const db = {
    provider: 'nhost-postgres',
    graphqlUrl,
    from: createQueryBuilder,
    async rpc(name, params = {}) {
      if (typeof rpcHandler !== 'function') {
        return { data: null, error: { code: 'RPC_UNAVAILABLE', message: `RPC handler missing for ${name}` } };
      }
      try {
        const result = await rpcHandler(db, name, params);
        return { data: result, error: null };
      } catch (err) {
        return { data: null, error: { code: 'RPC_ERROR', message: err?.message || `RPC ${name} failed.` } };
      }
    },
    async probeConnection(requiredTables = ['staff_users', 'farmers', 'bills', 'payments', 'account_ledger']) {
      const startedAt = Date.now();
      const missingTables = [];
      let lastError = null;
      let lastCode = null;
      let anyReachable = false;

      for (const tbl of requiredTables) {
        if (!SAFE_IDENT.test(tbl)) continue;
        const { error } = await runGraphql(`query Probe_${tbl} { ${tbl}(limit: 1) { id } }`);
        if (!error) {
          anyReachable = true;
        } else if (/field .* not found in type/i.test(error.message)) {
          anyReachable = true;
          missingTables.push(tbl);
        } else {
          lastError = error.message;
          lastCode = error.code;
          if (error.code === 'NHOST_AUTH_FAILED' || error.code === 'DATABASE_TIMEOUT' || error.code === 'DATABASE_NETWORK_ERROR') {
            return {
              connected: false,
              schema_ready: false,
              missing_tables: missingTables,
              error: lastError,
              error_code: lastCode,
              latency_ms: Date.now() - startedAt,
            };
          }
          missingTables.push(tbl);
        }
      }

      const schemaReady = anyReachable && missingTables.length === 0;
      return {
        connected: anyReachable,
        schema_ready: schemaReady,
        missing_tables: missingTables,
        error: schemaReady ? null : (lastError || `Missing tracked Hasura tables: ${missingTables.join(', ')}`),
        error_code: schemaReady ? null : (lastCode || 'SCHEMA_INCOMPLETE'),
        latency_ms: Date.now() - startedAt,
      };
    },
  };

  return db;
}
