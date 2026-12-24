package dev.homeos;

import android.app.job.*;

public final class BackupJob extends JobService {
  private volatile JobParameters current;

  @Override
  public boolean onStartJob(JobParameters params) {
    current = params;
    return ((Home) getApplication())
        .backup.startScheduled(
            () -> {
              if (current == params) jobFinished(params, false);
            });
  }

  @Override
  public boolean onStopJob(JobParameters params) {
    current = null;
    ((Home) getApplication()).backup.cancel();
    return true;
  }
}
