package be.wegenenverkeer.atomium.client.rxhttpclient;

import be.wegenenverkeer.atomium.client.AtomiumClient;
import be.wegenenverkeer.atomium.client.AtomiumFeed;
import be.wegenenverkeer.atomium.client.PageFetcher;
import be.wegenenverkeer.rxhttpclient.RxHttpClient;
import io.reactivex.rxjava3.disposables.CompositeDisposable;
import io.reactivex.rxjava3.disposables.Disposable;
import io.reactivex.rxjava3.processors.PublishProcessor;

import java.util.concurrent.CancellationException;

/**
 * A client for Atomium AtomPub feeds.
 *
 * <p>It is best-practice to create a single AtomiumClient for all feeds on a specific host.</p>
 * <p>
 * Created by Karel Maesen, Geovise BVBA on 16/03/15.
 */
public class RxHttpAtomiumClient implements AtomiumClient {
    private final CompositeDisposable pageFetchers = new CompositeDisposable();
    private final RxHttpClient rxHttpClient;
    private final PublishProcessor<Void> closed = PublishProcessor.create();
    private boolean closing;

    /**
     * Creates an AtomiumClient from the specified {@code PageFetcher} instance
     */
    public RxHttpAtomiumClient(RxHttpClient rxHttpClient) {
        this.rxHttpClient = rxHttpClient;
    }

    @Override
    public synchronized <E> AtomiumFeed<E> feed(PageFetcher<E> pageFetcher) {
        if (closing) {
            throw new IllegalStateException("Atomium client is closed");
        }
        pageFetchers.add(Disposable.fromRunnable(pageFetcher::close));
        return new AtomiumFeed<>(pageFetcher, closed);
    }

    public <E> RxHttpPageFetcher.Builder<E> getPageFetcherBuilder(String feedUrl, Class<E> entityTypeMarker) {
        return new RxHttpPageFetcher.Builder<>(rxHttpClient, feedUrl, entityTypeMarker);
    }

    /**
     * Cancel active subscriptions before closing the underlying fetchers.
     * Subscribers receive a {@link CancellationException}, even while waiting to retry or poll.
     */
    @Override
    public void close() {
        synchronized (this) {
            if (closing) {
                return;
            }
            closing = true;
        }

        // Subscriber callbacks and fetcher cleanup must run outside the lock.
        closed.onComplete();
        pageFetchers.dispose();
    }
}
