import http from 'k6/http';
import { check } from 'k6';
import { SharedArray } from 'k6/data';
import { Rate } from 'k6/metrics';

export const DEFAULT_BASE_URL = 'http://127.0.0.1:18089';
export const API_NAMES = ['bunches', 'home', 'photos', 'feed'];

const FIXTURE_PATH = '../.runtime/fixtures.json';
const PHOTO_PAGE_SIZE = 60;
const FEED_PAGE_SIZE = 20;
const MAX_DURATION_SECONDS = 24 * 60 * 60;

const API_METRIC_NAMES = {
    bunches: 'read_bunches',
    home: 'read_home',
    photos: 'read_photos',
    feed: 'read_feed',
};

const CHECK_NAMES = {
    bunches: 'bunches_contract',
    home: 'home_contract',
    photos: 'photos_contract',
    feed: 'feed_contract',
};

export const apiFailures = new Rate('api_failures');

function isPositiveId(value) {
    if (typeof value === 'number') {
        return Number.isInteger(value) && value > 0 && value <= Number.MAX_SAFE_INTEGER;
    }
    return typeof value === 'string' && /^[1-9][0-9]*$/.test(value);
}

function loadFixtures() {
    let parsed;
    try {
        parsed = JSON.parse(open(FIXTURE_PATH));
    } catch (_error) {
        throw new Error('fixtures.json must be valid JSON');
    }

    if (!Array.isArray(parsed) || parsed.length !== 20) {
        throw new Error('fixtures.json must contain exactly 20 fixture entries');
    }

    return parsed.map((entry) => {
        if (
            entry === null ||
            typeof entry !== 'object' ||
            !isPositiveId(entry.memberId) ||
            !isPositiveId(entry.bunchId) ||
            typeof entry.accessToken !== 'string' ||
            entry.accessToken.length === 0
        ) {
            throw new Error('fixtures.json contains an invalid fixture entry');
        }

        return {
            memberId: entry.memberId,
            bunchId: entry.bunchId,
            accessToken: entry.accessToken,
        };
    });
}

export const fixtures = new SharedArray('local-k6-289-fixtures', loadFixtures);

function envValue(name) {
    return __ENV[name];
}

export function boundedIntEnv(name, fallback, minimum, maximum) {
    const raw = envValue(name);
    if (raw === undefined) {
        return fallback;
    }
    if (!/^[0-9]+$/.test(raw)) {
        throw new Error(`${name} must be an integer between ${minimum} and ${maximum}`);
    }

    const value = Number(raw);
    if (!Number.isSafeInteger(value) || value < minimum || value > maximum) {
        throw new Error(`${name} must be an integer between ${minimum} and ${maximum}`);
    }
    return value;
}

export function boundedNumberEnv(name, fallback, minimum, maximum) {
    const raw = envValue(name);
    if (raw === undefined) {
        return fallback;
    }
    if (!/^(?:[0-9]+(?:\.[0-9]+)?)$/.test(raw)) {
        throw new Error(`${name} must be a number between ${minimum} and ${maximum}`);
    }

    const value = Number(raw);
    if (!Number.isFinite(value) || value < minimum || value > maximum) {
        throw new Error(`${name} must be a number between ${minimum} and ${maximum}`);
    }
    return value;
}

export function enumEnv(name, fallback, allowed) {
    const raw = envValue(name);
    const value = raw === undefined ? fallback : raw;
    if (!allowed.includes(value)) {
        throw new Error(`${name} must be one of: ${allowed.join(', ')}`);
    }
    return value;
}

function durationSeconds(value) {
    const match = /^([0-9]+(?:\.[0-9]+)?)(ms|s|m|h)$/.exec(value);
    if (!match) {
        return NaN;
    }

    const amount = Number(match[1]);
    const multiplier = {
        ms: 0.001,
        s: 1,
        m: 60,
        h: 60 * 60,
    }[match[2]];
    return amount * multiplier;
}

export function durationEnv(name, fallback, minimumSeconds = 1, maximumSeconds = MAX_DURATION_SECONDS) {
    const raw = envValue(name);
    const value = raw === undefined ? fallback : raw;
    const seconds = durationSeconds(value);
    if (!Number.isFinite(seconds) || seconds < minimumSeconds || seconds > maximumSeconds) {
        throw new Error(`${name} must be a duration between ${minimumSeconds}s and ${maximumSeconds}s`);
    }
    return value;
}

function isLoopbackIpv4(hostname) {
    const octets = hostname.split('.');
    if (octets.length !== 4 || octets[0] !== '127') {
        return false;
    }
    return octets.every((octet) => /^[0-9]+$/.test(octet) && Number(octet) <= 255);
}

function parseBaseUrl() {
    const raw = envValue('BASE_URL') === undefined ? DEFAULT_BASE_URL : envValue('BASE_URL');
    const match = /^(https?):\/\/(\[[0-9a-fA-F:]+\]|[A-Za-z0-9.-]+)(?::([0-9]+))?\/?$/.exec(raw);
    if (!match) {
        throw new Error('BASE_URL must be an HTTP(S) loopback origin without a path or query');
    }

    const protocol = match[1];
    const host = match[2];
    const hostname = host.startsWith('[') ? host.slice(1, -1).toLowerCase() : host.toLowerCase();
    const port = match[3];
    const validPort = port === undefined || (Number(port) >= 1 && Number(port) <= 65535);
    const loopback = hostname === 'localhost' || hostname === '::1' || isLoopbackIpv4(hostname);

    if (!validPort || !loopback) {
        throw new Error('BASE_URL must target a loopback host and valid port');
    }

    return `${protocol}://${host}${port === undefined ? '' : `:${port}`}`;
}

export const BASE_URL = parseBaseUrl();

export function fixtureForIteration() {
    const iteration = typeof __ITER === 'number' ? __ITER : 0;
    const vu = typeof __VU === 'number' ? __VU - 1 : 0;
    return fixtures[(iteration + Math.max(vu, 0)) % fixtures.length];
}

function endpointUrl(path) {
    return `${BASE_URL}${path}`;
}

function requestParams(api, fixture) {
    return {
        headers: {
            Authorization: `Bearer ${fixture.accessToken}`,
        },
        redirects: 0,
        tags: {
            api,
            name: API_METRIC_NAMES[api],
        },
    };
}

function pathFor(api, fixture, cursor) {
    switch (api) {
        case 'bunches':
            return '/api/v1/members/me/bunches';
        case 'home':
            return `/api/v1/bunches/${fixture.bunchId}/home`;
        case 'photos': {
            const query = [`size=${PHOTO_PAGE_SIZE}`];
            if (cursor !== undefined && cursor !== null) {
                query.push(`cursor=${encodeURIComponent(cursor)}`);
            }
            return `/api/v1/bunches/${fixture.bunchId}/photos?${query.join('&')}`;
        }
        case 'feed': {
            const query = [`size=${FEED_PAGE_SIZE}`];
            if (cursor !== undefined && cursor !== null) {
                query.push(`cursor=${encodeURIComponent(cursor)}`);
            }
            return `/api/v1/feed?${query.join('&')}`;
        }
        default:
            throw new Error('Unsupported API selector');
    }
}

function parseJson(response) {
    if (response === null || response === undefined || typeof response.json !== 'function') {
        return null;
    }
    try {
        return response.json();
    } catch (_error) {
        return null;
    }
}

function sameId(left, right) {
    return String(left) === String(right);
}

function hasPositiveNumber(value) {
    return typeof value === 'number' && Number.isFinite(value) && value > 0;
}

function hasText(value) {
    return typeof value === 'string' && value.length > 0;
}

function hasNextCursor(data) {
    return data !== null && typeof data === 'object' && hasText(data.nextCursor);
}

function hasBunchesData(data, fixture) {
    if (data === null || typeof data !== 'object' || !Array.isArray(data.activeBunches)) {
        return false;
    }

    return (
        hasPositiveNumber(data.activeCount) &&
        data.activeBunches.length > 0 &&
        data.activeBunches.some(
            (item) => item && item.bunch && sameId(item.bunch.id, fixture.bunchId)
        )
    );
}

function hasHomeData(data, fixture) {
    return (
        data !== null &&
        typeof data === 'object' &&
        data.bunch !== null &&
        typeof data.bunch === 'object' &&
        sameId(data.bunch.id, fixture.bunchId) &&
        hasText(data.bunch.name) &&
        hasPositiveNumber(data.memberCount) &&
        hasPositiveNumber(data.publishedCount)
    );
}

function hasPhotosData(data) {
    if (
        data === null ||
        typeof data !== 'object' ||
        !hasPositiveNumber(data.totalCount) ||
        !Array.isArray(data.photos) ||
        data.photos.length === 0
    ) {
        return false;
    }

    return data.photos.every(
        (photo) => photo && typeof photo === 'object' && isPositiveId(photo.photoId) && hasText(photo.thumbnailUrl)
    );
}

function hasFeedData(data) {
    if (
        data === null ||
        typeof data !== 'object' ||
        !hasPositiveNumber(data.bundleCount) ||
        !Array.isArray(data.items) ||
        data.items.length === 0
    ) {
        return false;
    }

    const validItems = data.items.every((item) => {
        if (!item || typeof item !== 'object') return false;
        if (item.type === 'FOLLOWING_CAUGHT_UP') return true;
        if (item.type === 'ADVERTISEMENT') {
            return item.advertisement && isPositiveId(item.advertisement.id) && hasText(item.advertisement.photoUrl);
        }
        return item.type === 'BUNDLE' && item.bundle && typeof item.bundle === 'object' && isPositiveId(item.bundle.id);
    });
    return validItems && data.items.filter((item) => item.type === 'BUNDLE').length === data.bundleCount;
}

function pageIds(api, data) {
    if (data === null || typeof data !== 'object') {
        return [];
    }

    if (api === 'photos' && Array.isArray(data.photos)) {
        return data.photos
            .map((photo) => photo && photo.photoId)
            .map((photoId) => String(photoId));
    }

    if (api === 'feed' && Array.isArray(data.items)) {
        return data.items
            .filter((item) => item && item.type === 'BUNDLE' && item.bundle)
            .map((item) => item.bundle.id)
            .map((bundleId) => String(bundleId));
    }

    return [];
}

function hasPaginationProgress(api, previousData, currentData, cursor) {
    const previousIds = pageIds(api, previousData);
    const currentIds = pageIds(api, currentData);
    if (previousIds.length === 0 || currentIds.length === 0) {
        return false;
    }

    const previousSet = new Set(previousIds);
    const currentSet = new Set(currentIds);
    if (previousSet.size !== previousIds.length || currentSet.size !== currentIds.length) {
        return false;
    }

    if (currentIds.some((id) => previousSet.has(id))) {
        return false;
    }

    return !hasNextCursor(currentData) || currentData.nextCursor !== cursor;
}

function hasContractData(api, data, fixture) {
    switch (api) {
        case 'bunches':
            return hasBunchesData(data, fixture);
        case 'home':
            return hasHomeData(data, fixture);
        case 'photos':
            return hasPhotosData(data);
        case 'feed':
            return hasFeedData(data);
        default:
            return false;
    }
}

export function requestAndCheck(api, fixture, options = {}) {
    const cursor = options.cursor;
    const requireCursor = options.requireCursor === true;
    const requireHasNext = options.requireHasNext === true;
    const requireProgress = options.requireProgress === true;
    const previousData = options.previousData;
    let response = null;

    try {
        response = http.get(endpointUrl(pathFor(api, fixture, cursor)), requestParams(api, fixture));
    } catch (_error) {
        response = null;
    }

    const envelope = parseJson(response);
    const passed =
        response !== null &&
        response.status === 200 &&
        envelope !== null &&
        envelope.success === true &&
        hasContractData(api, envelope.data, fixture) &&
        (!requireCursor || hasNextCursor(envelope.data)) &&
        (!requireHasNext || (envelope.data.hasNext === true && hasNextCursor(envelope.data))) &&
        (!requireProgress || hasPaginationProgress(api, previousData, envelope.data, cursor));

    const checked = check(
        response || {},
        {
            [CHECK_NAMES[api]]: () => passed,
        },
        { api }
    );
    apiFailures.add(!checked, { api });

    return {
        ok: checked,
        data: checked ? envelope.data : null,
    };
}

export function cursorOrInvalid(result) {
    if (result && result.data && hasNextCursor(result.data)) {
        return result.data.nextCursor;
    }
    return 'missing-cursor';
}

function thresholdSet() {
    return [
        { threshold: 'p(95)<500' },
        { threshold: 'p(95)<1000', abortOnFail: true, delayAbortEval: '15s' },
    ];
}

function failureThresholdSet() {
    return [
        { threshold: 'rate<0.01' },
        { threshold: 'rate<0.05', abortOnFail: true, delayAbortEval: '15s' },
    ];
}

export function readThresholds(apis = API_NAMES) {
    const thresholds = {
        dropped_iterations: ['count==0'],
    };

    for (const api of apis) {
        thresholds[`http_req_duration{api:${api}}`] = thresholdSet();
        thresholds[`http_req_failed{api:${api}}`] = failureThresholdSet();
        thresholds[`api_failures{api:${api}}`] = failureThresholdSet();
        thresholds[`checks{api:${api}}`] = ['rate==1'];
    }

    return thresholds;
}

export function smokeThresholds() {
    const thresholds = {
        dropped_iterations: ['count==0'],
    };

    for (const api of API_NAMES) {
        thresholds[`http_req_failed{api:${api}}`] = ['rate==0'];
        thresholds[`api_failures{api:${api}}`] = ['rate==0'];
        thresholds[`checks{api:${api}}`] = ['rate==1'];
    }

    return thresholds;
}

export function arrivalScenario(rate, duration) {
    const preAllocatedVUs = Math.max(1, Math.min(100, rate * 2));
    const maxVUs = Math.max(preAllocatedVUs, Math.min(1000, rate * 10));
    return {
        executor: 'constant-arrival-rate',
        rate,
        timeUnit: '1s',
        duration,
        preAllocatedVUs,
        maxVUs,
    };
}

function aggregateSummary(data) {
    const metrics = {};
    const source = data && data.metrics ? data.metrics : {};

    Object.keys(source)
        .sort()
        .forEach((name) => {
            const metric = source[name];
            metrics[name] = {
                type: metric.type,
                values: metric.values,
            };
            if (metric.thresholds !== undefined) {
                metrics[name].thresholds = metric.thresholds;
            }
        });

    return { metrics };
}

export function handleSummary(data) {
    const summary = JSON.stringify(aggregateSummary(data), null, 2);
    const destination = __ENV.SUMMARY_PATH;
    if (destination) {
        return { [destination]: summary };
    }
    return {};
}
