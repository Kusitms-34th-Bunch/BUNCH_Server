import {
    API_NAMES,
    arrivalScenario,
    boundedIntEnv,
    durationEnv,
    fixtureForIteration,
    readThresholds,
    requestAndCheck,
    handleSummary,
} from './common.js';

export { handleSummary };

export const RATE = boundedIntEnv('RATE', 40, 1, 1000);
export const DURATION = durationEnv('DURATION', '60s');

export const options = {
    scenarios: {
        mixed_read: arrivalScenario(RATE, DURATION),
    },
    thresholds: readThresholds(API_NAMES),
};

export default function () {
    const index = (typeof __ITER === 'number' ? __ITER : 0) + (typeof __VU === 'number' ? __VU - 1 : 0);
    const api = API_NAMES[Math.abs(index) % API_NAMES.length];
    requestAndCheck(api, fixtureForIteration());
}
