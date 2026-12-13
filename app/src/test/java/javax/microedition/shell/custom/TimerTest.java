/*
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package javax.microedition.shell.custom;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.util.Date;
import java.lang.reflect.Field;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BiConsumer;
import javax.microedition.shell.GuestTimingBridge;
import javax.microedition.shell.timing.TimingSession;
import javax.microedition.shell.timing.TimingMode;
import javax.microedition.shell.timing.TimingTimeSource;

public class TimerTest {
	@Test
	public void purgeRemovesCancelledTasksFromBothDeadlineQueues() {
		Timer timer = new Timer(true);
		try {
			long now = System.currentTimeMillis();
			int[] minutes = {1, 10, 2, 11, 12, 3, 4};
			for (int minute : minutes) {
				long delay = TimeUnit.MINUTES.toMillis(minute);
				TimerTask relative = new TimerTask() {
					@Override
					public void run() {
					}
				};
				TimerTask absolute = new TimerTask() {
					@Override
					public void run() {
					}
				};
				timer.schedule(relative, delay);
				timer.schedule(absolute, new Date(now + delay));
				if (minute == 12 || minute == 4) {
					relative.cancel();
					absolute.cancel();
				}
			}

			assertEquals(4, timer.purge());
			assertEquals(0, timer.purge());
		} finally {
			timer.cancel();
		}
	}

	@Test
	public void boundTimerWorkerExitsWhenItsTimingSessionCloses() throws Exception {
		TimingSession session = new TimingSession(new HostTimeSource(), 100, 1L);
		GuestTimingBridge.install(session);
		Timer timer = null;
		try {
			timer = new Timer("timing-test", true);
			Thread worker = workerOf(timer);
			long startupDeadline = System.nanoTime() + 1_000_000_000L;
			while (!worker.isAlive() && System.nanoTime() < startupDeadline) {
				Thread.yield();
			}
			assertTrue(worker.isAlive());
			session.close();
			worker.join(1_000L);
			assertFalse(worker.isAlive());
		} finally {
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void persistentTimerRegistrationSurvivesGuestSleepRegistration() throws Exception {
		TimingSession session = new TimingSession(new HostTimeSource(), 100, 1L);
		GuestTimingBridge.install(session);
		Timer timer = null;
		try {
			timer = new Timer("timing-test-idle", true);
			Thread worker = workerOf(timer);
			CountDownLatch ran = new CountDownLatch(1);
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					ran.countDown();
				}
			}, 20L);

			assertTrue(ran.await(1L, TimeUnit.SECONDS));
			long idleDeadline = System.nanoTime() + 1_000_000_000L;
			while (worker.getState() != Thread.State.WAITING
					&& System.nanoTime() < idleDeadline) {
				Thread.yield();
			}
			assertTrue(worker.getState() == Thread.State.WAITING);

			session.close();
			worker.join(1_000L);
			assertFalse(worker.isAlive());
		} finally {
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void realWallClockAbsoluteTimerWakesWhenSessionCloses() throws Exception {
		TimingSession session = new TimingSession(
				new HostTimeSource(), 400, 1L, TimingMode.REAL_WALL_CLOCK);
		GuestTimingBridge.install(session);
		Timer timer = null;
		try {
			timer = new Timer("timing-test-real-wall", true);
			Thread worker = workerOf(timer);
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					throw new AssertionError("Timer task should not run before session close");
				}
			}, new Date(System.currentTimeMillis() + 60_000L));

			Thread.sleep(20L);
			assertTrue(worker.isAlive());
			session.close();
			worker.join(1_000L);
			assertFalse(worker.isAlive());
		} finally {
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void oneTimerCanMixRelativeAndAbsoluteDateDeadlines() throws Exception {
		TimingSession session = new TimingSession(new HostTimeSource(), 100, 1L);
		GuestTimingBridge.install(session);
		Timer timer = null;
		try {
			timer = new Timer("timing-test-mixed-domains", true);
			CountDownLatch absoluteRan = new CountDownLatch(1);
			TimerTask relative = new TimerTask() {
				@Override
				public void run() {
					// Keep a recurring relative task ahead of the absolute task in the old raw heap.
				}
			};
			timer.schedule(relative, 1L, 1L);
			long target = GuestTimingBridge.currentTimeMillis() + 60L;
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					absoluteRan.countDown();
					relative.cancel();
				}
			}, new Date(target));

			assertTrue(absoluteRan.await(1L, TimeUnit.SECONDS));
		} finally {
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void scheduledExecutionTimePreservesAbsoluteDateTarget() throws Exception {
		TimingSession session = new TimingSession(new HostTimeSource(), 100, 1L);
		GuestTimingBridge.install(session);
		Timer timer = null;
		try {
			timer = new Timer("timing-test-scheduled-time", true);
			long target = GuestTimingBridge.currentTimeMillis() + 60L;
			AtomicLong observed = new AtomicLong(Long.MIN_VALUE);
			CountDownLatch ran = new CountDownLatch(1);
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					observed.set(scheduledExecutionTime());
					ran.countDown();
				}
			}, new Date(target));

			assertTrue(ran.await(1L, TimeUnit.SECONDS));
			assertEquals(target, observed.get());
		} finally {
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void absoluteFixedRateRetainsOriginalPastDeadlineAndReadsDateOnce() throws Exception {
		TimingSession session = new TimingSession(new HostTimeSource(), 100, 1L);
		GuestTimingBridge.install(session);
		Timer timer = null;
		try {
			timer = new Timer("timing-test-absolute-fixed-rate", true);
			long target = GuestTimingBridge.currentTimeMillis() - 120L;
			AtomicInteger dateReads = new AtomicInteger();
			Date requested = new Date(target) {
				@Override
				public long getTime() {
					dateReads.incrementAndGet();
					return target;
				}
			};
			AtomicLong firstScheduled = new AtomicLong(Long.MIN_VALUE);
			AtomicLong secondScheduled = new AtomicLong(Long.MIN_VALUE);
			CountDownLatch secondRan = new CountDownLatch(1);
			AtomicInteger runs = new AtomicInteger();
			TimerTask task = new TimerTask() {
				@Override
				public void run() {
					if (runs.getAndIncrement() == 0) {
						firstScheduled.set(scheduledExecutionTime());
					} else {
						secondScheduled.set(scheduledExecutionTime());
						cancel();
						secondRan.countDown();
					}
				}
			};
			timer.scheduleAtFixedRate(task, requested, 50L);

			assertTrue(secondRan.await(1L, TimeUnit.SECONDS));
			assertEquals(1, dateReads.get());
			assertEquals(target, firstScheduled.get());
			assertEquals(target + 50L, secondScheduled.get());
		} finally {
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void zeroDelayTaskCanBeCancelledBeforeDispatch() throws Exception {
		TimingSession session = new TimingSession(new HostTimeSource(), 100, 1L);
		GuestTimingBridge.install(session);
		Timer timer = null;
		try {
			timer = new Timer("timing-test-zero-delay-cancel", true);
			CountDownLatch blockerStarted = new CountDownLatch(1);
			CountDownLatch releaseBlocker = new CountDownLatch(1);
			TimerTask blocker = new TimerTask() {
				@Override
				public void run() {
					blockerStarted.countDown();
					try {
						releaseBlocker.await(1L, TimeUnit.SECONDS);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
					}
				}
			};
			timer.schedule(blocker, 0L);
			assertTrue(blockerStarted.await(1L, TimeUnit.SECONDS));

			CountDownLatch cancelledTaskRan = new CountDownLatch(1);
			TimerTask cancelledTask = new TimerTask() {
				@Override
				public void run() {
					cancelledTaskRan.countDown();
				}
			};
			timer.schedule(cancelledTask, 0L);
			assertTrue(cancelledTask.cancel());
			releaseBlocker.countDown();
			assertFalse(cancelledTaskRan.await(200L, TimeUnit.MILLISECONDS));
		} finally {
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void speedTransitionReevaluatesSleepingRelativeTimerDeadline() throws Exception {
		TimingSession session = new TimingSession(new HostTimeSource(), 100, 1L);
		GuestTimingBridge.install(session);
		Timer timer = null;
		try {
			timer = new Timer("timing-test-speed-transition", true);
			CountDownLatch ran = new CountDownLatch(1);
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					ran.countDown();
				}
			}, 1_000L);
			Thread.sleep(80L);
			session.updateSpeedPercent(1_600);
			assertTrue(ran.await(500L, TimeUnit.MILLISECONDS));
		} finally {
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void realWallRelativeScheduledExecutionTimeFollowsSpeedTransition() throws Exception {
		TimingSession session = new TimingSession(
				new HostTimeSource(), 100, 1L, TimingMode.REAL_WALL_CLOCK);
		GuestTimingBridge.install(session);
		Timer timer = null;
		CountDownLatch blockerStarted = new CountDownLatch(1);
		CountDownLatch releaseBlocker = new CountDownLatch(1);
		try {
			timer = new Timer("timing-test-real-wall-relative", true);
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					blockerStarted.countDown();
					try {
						releaseBlocker.await(1L, TimeUnit.SECONDS);
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
					}
				}
			}, 0L);
			assertTrue(blockerStarted.await(1L, TimeUnit.SECONDS));

			long initialWallTime = System.currentTimeMillis();
			AtomicLong observedScheduledTime = new AtomicLong(Long.MIN_VALUE);
			CountDownLatch targetRan = new CountDownLatch(1);
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					observedScheduledTime.set(scheduledExecutionTime());
					targetRan.countDown();
				}
			}, 1_000L);

			session.updateSpeedPercent(400);
			releaseBlocker.countDown();
			assertTrue(targetRan.await(1L, TimeUnit.SECONDS));
			assertTrue(observedScheduledTime.get() < initialWallTime + 700L,
					"scheduledExecutionTime retained the old speed projection: " + observedScheduledTime.get());
		} finally {
			releaseBlocker.countDown();
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void oneShotTaskExceptionLeavesTimerUsable() throws Exception {
		assertTaskExceptionIsContained((timer, task) -> timer.schedule(task, 0L));
	}

	@Test
	public void fixedDelayTaskExceptionCancelsOnlyFailedTask() throws Exception {
		assertTaskExceptionIsContained((timer, task) -> timer.schedule(task, 0L, 1L));
	}

	@Test
	public void fixedRateTaskExceptionCancelsAlreadyQueuedOccurrence() throws Exception {
		assertTaskExceptionIsContained((timer, task) -> timer.scheduleAtFixedRate(task, 0L, 1L));
	}

	private static void assertTaskExceptionIsContained(
			BiConsumer<Timer, TimerTask> scheduleFailure) throws Exception {
		TimingSession session = new TimingSession(new HostTimeSource(), 100, 1L);
		GuestTimingBridge.install(session);
		Timer timer = null;
		CountDownLatch releaseFailure = new CountDownLatch(1);
		try {
			timer = new Timer("timing-test-contained-exception", true);
			Thread worker = workerOf(timer);
			AtomicReference<Throwable> uncaught = new AtomicReference<>();
			worker.setUncaughtExceptionHandler((thread, throwable) -> uncaught.set(throwable));
			CountDownLatch failureStarted = new CountDownLatch(1);
			CountDownLatch healthyRan = new CountDownLatch(1);
			CountDownLatch laterRan = new CountDownLatch(1);
			AtomicInteger failedRuns = new AtomicInteger();
			TimerTask failed = new TimerTask() {
				@Override
				public void run() {
					failedRuns.incrementAndGet();
					failureStarted.countDown();
					try {
						if (!releaseFailure.await(1L, TimeUnit.SECONDS)) {
							throw new AssertionError("Failed task was not released");
						}
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						throw new AssertionError(e);
					}
					throw new NullPointerException("Expected guest callback failure");
				}
			};
			scheduleFailure.accept(timer, failed);
			assertTrue(failureStarted.await(1L, TimeUnit.SECONDS));
			// Queue healthy work before the failure so it must survive on this same Timer.
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					healthyRan.countDown();
				}
			}, 0L);
			releaseFailure.countDown();
			assertTrue(healthyRan.await(1L, TimeUnit.SECONDS));
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					laterRan.countDown();
				}
			}, 0L);
			assertTrue(laterRan.await(1L, TimeUnit.SECONDS));
			assertEquals(1, failedRuns.get());
			assertFalse(failed.cancel(), "failed task must already be cancelled");
			assertTrue(worker.isAlive());
			assertNull(uncaught.get());
			session.close();
			worker.join(1_000L);
			assertFalse(worker.isAlive(), "contained failures must not prevent session cleanup");
		} finally {
			releaseFailure.countDown();
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void failedTaskPreservesCancellationOverrideCleanup() throws Exception {
		assertFailedTaskCancellationOverride(true);
	}

	@Test
	public void failedTaskIsCancelledEvenIfOverrideDoesNotDelegate() throws Exception {
		assertFailedTaskCancellationOverride(false);
	}

	private static void assertFailedTaskCancellationOverride(boolean callsSuper) throws Exception {
		Timer timer = new Timer("timing-test-cancellation-override", true);
		CountDownLatch releaseFailure = new CountDownLatch(1);
		try {
			Thread worker = workerOf(timer);
			AtomicReference<Throwable> uncaught = new AtomicReference<>();
			worker.setUncaughtExceptionHandler((thread, throwable) -> uncaught.set(throwable));
			CountDownLatch failureStarted = new CountDownLatch(1);
			CountDownLatch healthyRan = new CountDownLatch(1);
			AtomicInteger failedRuns = new AtomicInteger();
			AtomicInteger cleanupCalls = new AtomicInteger();
			AtomicReference<Boolean> delegatedCancellation = new AtomicReference<>();
			TimerTask failed = new TimerTask() {
				@Override
				public boolean cancel() {
					cleanupCalls.incrementAndGet();
					if (callsSuper) {
						boolean result = super.cancel();
						delegatedCancellation.set(result);
						return result;
					}
					return false;
				}

				@Override
				public void run() {
					failedRuns.incrementAndGet();
					failureStarted.countDown();
					try {
						if (!releaseFailure.await(1L, TimeUnit.SECONDS)) {
							throw new AssertionError("Failed task was not released");
						}
					} catch (InterruptedException e) {
						Thread.currentThread().interrupt();
						throw new AssertionError(e);
					}
					throw new NullPointerException("Expected failure with a cancellation override");
				}
			};
			timer.scheduleAtFixedRate(failed, 0L, 1L);
			assertTrue(failureStarted.await(1L, TimeUnit.SECONDS));
			// A queued fixed-rate occurrence would run again before this later healthy task.
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					healthyRan.countDown();
				}
			}, 20L);
			releaseFailure.countDown();
			assertTrue(healthyRan.await(1L, TimeUnit.SECONDS));
			assertEquals(1, failedRuns.get());
			assertEquals(1, cleanupCalls.get());
			// The override sees the same cancellation state/result as an ordinary caller.
			assertEquals(callsSuper ? Boolean.TRUE : null, delegatedCancellation.get());
			assertTrue(worker.isAlive());
			assertNull(uncaught.get());
		} finally {
			releaseFailure.countDown();
			timer.cancel();
		}
	}

	@Test
	public void cancellationOverrideFailureEscapesAfterOriginalFailureIsLogged() throws Exception {
		Timer timer = new Timer("timing-test-cancellation-failure", true);
		PrintStream originalError = System.err;
		ByteArrayOutputStream log = new ByteArrayOutputStream();
		try (PrintStream capturedError = new PrintStream(log, true, "UTF-8")) {
			System.setErr(capturedError);
			Thread worker = workerOf(timer);
			AtomicReference<Throwable> uncaught = new AtomicReference<>();
			worker.setUncaughtExceptionHandler((thread, throwable) -> uncaught.set(throwable));
			RuntimeException expected = new IllegalStateException("guest cleanup failure");
			timer.schedule(new TimerTask() {
				@Override
				public boolean cancel() {
					throw expected;
				}

				@Override
				public void run() {
					throw new NullPointerException("original guest callback failure");
				}
			}, 0L, 1L);
			worker.join(1_000L);
			assertFalse(worker.isAlive());
			assertSame(expected, uncaught.get());
			assertTrue(log.toString("UTF-8").contains("original guest callback failure"));
		} finally {
			System.setErr(originalError);
			timer.cancel();
		}
	}

	@Test
	public void timerTaskErrorTerminatesWorkerAndIsNotSwallowed() throws Exception {
		Timer timer = new Timer("timing-test-error", true);
		try {
			Thread worker = workerOf(timer);
			AtomicReference<Throwable> uncaught = new AtomicReference<>();
			CountDownLatch ran = new CountDownLatch(1);
			worker.setUncaughtExceptionHandler((thread, throwable) -> uncaught.set(throwable));
			AssertionError expected = new AssertionError("timer failure");
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					ran.countDown();
					throw expected;
				}
			}, 0L);

			assertTrue(ran.await(1L, TimeUnit.SECONDS));
			worker.join(1_000L);
			assertFalse(worker.isAlive());
			assertSame(expected, uncaught.get());
			try {
				timer.schedule(new TimerTask() {
					@Override
					public void run() {
					}
				}, 0L);
				fail("a Timer whose worker terminated must reject new tasks");
			} catch (IllegalStateException expectedState) {
				// Expected.
			}
		} finally {
			timer.cancel();
		}
	}

	@Test
	public void schedulerExceptionIsNotContainedAsTaskFailure() throws Exception {
		AtomicReference<RuntimeException> clockFailure = new AtomicReference<>();
		HostTimeSource host = new HostTimeSource();
		TimingSession session = new TimingSession(new TimingTimeSource() {
			@Override
			public long monotonicNanos() {
				RuntimeException failure = clockFailure.get();
				if (failure != null) throw failure;
				return host.monotonicNanos();
			}

			@Override
			public long wallTimeMillis() {
				return host.wallTimeMillis();
			}
		}, 100, 1L);
		GuestTimingBridge.install(session);
		Timer timer = null;
		try {
			timer = new Timer("timing-test-scheduler-failure", true);
			Thread worker = workerOf(timer);
			AtomicReference<Throwable> uncaught = new AtomicReference<>();
			worker.setUncaughtExceptionHandler((thread, throwable) -> uncaught.set(throwable));
			RuntimeException expected = new IllegalStateException("scheduler clock failure");
			timer.schedule(new TimerTask() {
				@Override
				public void run() {
					// The callback returns normally; the next scheduler clock read must escape.
					clockFailure.set(expected);
				}
			}, 0L, 1L);
			worker.join(1_000L);
			assertFalse(worker.isAlive());
			assertSame(expected, uncaught.get());
		} finally {
			clockFailure.set(null);
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void fixedDelaySchedulesFromActualExecutionTime() throws Exception {
		TimingSession session = new TimingSession(new HostTimeSource(), 100, 1L);
		GuestTimingBridge.install(session);
		Timer timer = null;
		try {
			timer = new Timer("timing-test-fixed-delay", true);
			CountDownLatch firstStarted = new CountDownLatch(1);
			CountDownLatch secondRan = new CountDownLatch(1);
			AtomicInteger runs = new AtomicInteger();
			AtomicLong firstScheduled = new AtomicLong();
			AtomicLong secondScheduled = new AtomicLong();
			TimerTask task = new TimerTask() {
				@Override
				public void run() {
					if (runs.getAndIncrement() == 0) {
						firstScheduled.set(scheduledExecutionTime());
						firstStarted.countDown();
						try {
							Thread.sleep(180L);
						} catch (InterruptedException e) {
							Thread.currentThread().interrupt();
						}
					} else {
						secondScheduled.set(scheduledExecutionTime());
						secondRan.countDown();
						cancel();
					}
				}
			};
			timer.schedule(task, 1L, 100L);
			assertTrue(firstStarted.await(1L, TimeUnit.SECONDS));
			assertTrue(secondRan.await(1L, TimeUnit.SECONDS));
			// A completion-relative implementation would publish roughly 280 ms here
			// (180 ms callback + 100 ms period). CLDC fixed-delay uses the prior dispatch
			// time, so the nominal dates remain one period apart.
			long scheduledDelta = secondScheduled.get() - firstScheduled.get();
			assertTrue(scheduledDelta >= 70L && scheduledDelta < 220L,
					"fixed-delay drifted from dispatch time: " + scheduledDelta);
		} finally {
			if (timer != null) {
				timer.cancel();
			}
			GuestTimingBridge.clear(session);
		}
	}

	@Test
	public void rejectsRelativeDelayWhenDeadlineOverflows() {
		Timer timer = new Timer("timing-test-overflow", true);
		try {
			try {
				timer.schedule(new TimerTask() {
					@Override
					public void run() {
						fail("overflowing task must never run");
					}
				}, Long.MAX_VALUE);
				fail("expected IllegalArgumentException");
			} catch (IllegalArgumentException expected) {
				// Required by the CLDC schedule(delay) contract.
			}
		} finally {
			timer.cancel();
		}
	}

	private static Thread workerOf(Timer timer) throws Exception {
		Field field = Timer.class.getDeclaredField("impl");
		field.setAccessible(true);
		return (Thread) field.get(timer);
	}

	private static final class HostTimeSource implements TimingTimeSource {
		private final long monotonicAnchor = System.nanoTime();
		private final long wallAnchor = System.currentTimeMillis();

		@Override
		public long monotonicNanos() {
			return System.nanoTime() - monotonicAnchor;
		}

		@Override
		public long wallTimeMillis() {
			return wallAnchor + (System.nanoTime() - monotonicAnchor) / 1_000_000L;
		}
	}
}
