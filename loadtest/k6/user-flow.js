import {
    API_NAMES,
    arrivalScenario,
    boundedIntEnv,
    cursorOrInvalid,
    durationEnv,
    fixtureForIteration,
    readThresholds,
    requestAndCheck,
    handleSummary,
} from './common.js';

export { handleSummary };

export const RATE = boundedIntEnv('RATE', 5, 1, 1000);
export const DURATION = durationEnv('DURATION', '120s');

export const options = {
    scenarios: {
        user_flow: arrivalScenario(RATE, DURATION),
    },
    thresholds: readThresholds(API_NAMES),
};

export default function () {
    const fixture = fixtureForIteration();

    requestAndCheck('bunches', fixture);
    requestAndCheck('home', fixture);

    const photos = requestAndCheck('photos', fixture, { requireCursor: true });
    requestAndCheck('photos', fixture, {
        cursor: cursorOrInvalid(photos),
        previousData: photos.data,
        requireProgress: true,
    });

    const feed = requestAndCheck('feed', fixture, { requireCursor: true, requireHasNext: true });
    requestAndCheck('feed', fixture, {
        cursor: cursorOrInvalid(feed),
        previousData: feed.data,
        requireProgress: true,
    });
}
