package be.wegenenverkeer.atomium.client;

import be.wegenenverkeer.atomium.client.rxhttpclient.RxHttpAtomiumClient;
import io.reactivex.rxjava3.core.Single;
import io.reactivex.rxjava3.subjects.SingleSubject;
import io.reactivex.rxjava3.subscribers.TestSubscriber;
import org.junit.Test;

import java.util.Optional;
import java.util.concurrent.CancellationException;

import static be.wegenenverkeer.atomium.client.FeedPositionStrategies.fromStart;
import static org.junit.Assert.*;

public class ClientCloseTest {
    // The supplied fetchers do not use an HTTP transport.
    private final RxHttpAtomiumClient client = new RxHttpAtomiumClient(null);

    @Test
    public void closeCancelsEveryFeedBeforeClosingTheFetchers() {
        var first = new TestFetcher();
        var second = new TestFetcher();
        var entries = client.feed(first).fetchEntries(fromStart()).test();
        var head = client.feed(second).fetchHeadPage().test();
        assertTrue(first.request.hasObservers());
        assertTrue(second.request.hasObservers());

        client.close();
        client.close();

        entries.assertFailure(CancellationException.class);
        head.assertFailure(CancellationException.class);
        assertFalse(first.request.hasObservers());
        assertFalse(second.request.hasObservers());
        assertEquals(1, first.closeCount);
        assertEquals(1, second.closeCount);
    }

    @Test
    public void closeDoesNotWaitForTheNextRetry() {
        var fetcher = new TestFetcher();
        var head = client.feed(fetcher).fetchHeadPage().test();
        fetcher.request.onError(new RuntimeException("unavailable"));
        assertEquals(1, fetcher.retries);
        head.assertNotComplete().assertNoErrors();

        client.close();

        head.assertFailure(CancellationException.class);
        assertEquals(1, fetcher.retries);
    }

    @Test
    public void lateSubscriptionsDoNotStartPolling() {
        var fetcher = new TestFetcher();
        var entries = client.feed(fetcher).fetchEntries(fromStart());

        client.close();

        entries.test().assertFailure(CancellationException.class);
        assertFalse(fetcher.request.hasObservers());
    }

    @Test
    public void closeCancelsTheWaitForAPollPosition() {
        var fetcher = new TestFetcher();
        var waiting = SingleSubject.<FeedPosition>create();
        var entries = client.feed(fetcher).fetchEntries(new FeedPositionStrategy() {
            @Override
            public <E> Single<FeedPosition> getNextFeedPosition(CachedFeedPage<E> page) {
                return waiting;
            }
        }).test();
        fetcher.request.onSuccess(new EmptyCachedFeedPage<>("head", Optional.empty()));
        assertTrue(waiting.hasObservers());

        client.close();

        assertFalse(waiting.hasObservers());
        entries.assertFailure(CancellationException.class);
    }

    @Test
    public void aCancelledSubscriptionIsNotSignalledAgain() {
        var feed = client.feed(new TestFetcher());
        var other = new TestSubscriber<FeedEntry<String>>();
        var first = feed.fetchEntries(fromStart()).doOnError(error -> other.cancel()).test();
        feed.fetchEntries(fromStart()).subscribe(other);

        client.close();

        first.assertFailure(CancellationException.class);
        other.assertNoErrors().assertNotComplete();
    }

    @Test(expected = IllegalStateException.class)
    public void closedClientRejectsNewFeeds() {
        client.close();
        client.feed(new TestFetcher());
    }

    private static class TestFetcher implements PageFetcher<String> {
        final SingleSubject<CachedFeedPage<String>> request = SingleSubject.create();
        int retries;
        int closeCount;

        @Override
        public Single<CachedFeedPage<String>> fetch(String url, Optional<String> etag) {
            return request;
        }

        @Override
        public void close() {
            assertFalse(request.hasObservers());
            closeCount++;
        }

        @Override
        public Class<String> getEntryTypeMarker() {
            return String.class;
        }

        @Override
        public RetryStrategy getRetryStrategy() {
            return (count, error) -> {
                retries++;
                return 60_000L;
            };
        }

        @Override
        public RecoveryStrategy getRecoveryStrategy() {
            return count -> {};
        }
    }
}
