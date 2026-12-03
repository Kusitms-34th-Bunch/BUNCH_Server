import {
    API_NAMES,
    arrivalScenario,
    boundedIntEnv,
    durationEnv,
    enumEnv,
    fixtureForIteration,
    readThresholds,
    requestAndCheck,
    handleSummary,
} from './common.js';

export { handleSummary };

export const API = enumEnv('API', 'bunches', API_NAMES);
export const RATE = boundedIntEnv('RATE', 5, 1, 1000);
export const DURATION = durationEnv('DURATION', '120s');

export const options = {
    scenarios: {
        api_baseline: arrivalScenario(RATE, DURATION),
    },
    thresholds: readThresholds([API]),
};

export default function () {
    requestAndCheck(API, fixtureForIteration());
}
