package app.winstonpub.tv;
import java.util.concurrent.*;
/** Shared limit for background network and image work. */
final class NetworkJobs {
    static final ExecutorService POOL=Executors.newFixedThreadPool(3);
    private NetworkJobs() {}
}