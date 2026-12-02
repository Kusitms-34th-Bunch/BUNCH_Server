import { sleep } from 'k6';
import {
    boundedNumberEnv,
    cursorOrInvalid,
    durationEnv,
    fixtureForIteration,
    requestAndCheck,
    smokeThresholds,
    handleSummary,
} from './common.js';

export { handleSummary };

export const SMOKE_DURATION = durationEnv('SMOKE_DURATION', '30s', 1, 300);
export const SMOKE_SLEEP_SECONDS = boundedNumberEnv('SMOKE_SLEEP_SECONDS', 1, 0, 10);

export const options = {
    vus: 1,
    duration: SMOKE_DURATION,
    thresholds: smokeThresholds(),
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

    sleep(SMOKE_SLEEP_SECONDS);
}
