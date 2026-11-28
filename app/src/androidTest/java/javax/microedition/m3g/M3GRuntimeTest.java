// SPDX-License-Identifier: Apache-2.0
package javax.microedition.m3g;

import android.content.Context;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import javax.microedition.lcdui.Graphics;
import javax.microedition.lcdui.Image;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/**
 * Runtime characterization for the public JSR-184 surface that crosses the
 * Android/JNI/native M3G boundary. The regular Android CI still compiles the
 * supported ARM64 artifact; this suite executes the same native code on a
 * hosted 64-bit Android Emulator so pointer-width and JNI assumptions are
 * exercised at runtime as well.
 */
@RunWith(AndroidJUnit4.class)
public class M3GRuntimeTest {
	private static final String TAG = "JLModM3GRuntime";
	private static final int SIZE = 64;
	private static final int RGB_MASK = 0x00FFFFFF;
	private static final int BACKGROUND_ARGB = 0xFF17324D;
	private static final float EPSILON = 0.0001f;

	private Graphics3D g3d;

	@Before
	public void setUp() {
		loadTargetNativeLibraries();
		g3d = Graphics3D.getInstance();
		cleanupContext();
	}

	@After
	public void tearDown() {
		cleanupContext();
	}

	@Test
	public void interruptedCallerWaitsForNativeOperationAndRetainsInterrupt() throws Exception {
		java.util.concurrent.CountDownLatch started = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.CountDownLatch proceed = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.CountDownLatch returned = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.atomic.AtomicReference<Throwable> failure =
				new java.util.concurrent.atomic.AtomicReference<>();
		Thread caller = new Thread(() -> {
			Thread.currentThread().interrupt();
			try {
				Platform.executeInUIThread(new M3gRunnable() {
					@Override public void doRun() {
						started.countDown();
						try {
							if (!proceed.await(5, java.util.concurrent.TimeUnit.SECONDS)) {
								throw new AssertionError("Test did not release native worker");
							}
						} catch (InterruptedException e) {
							throw new AssertionError(e);
						}
					}
				});
				assertTrue(Thread.currentThread().isInterrupted());
			} catch (Throwable error) {
				failure.set(error);
			} finally {
				returned.countDown();
			}
		}, "interrupted-M3G-caller");
		caller.start();
		try {
			assertTrue(started.await(5, java.util.concurrent.TimeUnit.SECONDS));
			assertFalse("Caller returned before JNI operation completed",
					returned.await(250, java.util.concurrent.TimeUnit.MILLISECONDS));
		} finally {
			proceed.countDown();
			caller.join(5000);
		}
		assertFalse("Caller did not complete", caller.isAlive());
		if (failure.get() != null) throw new AssertionError(failure.get());
	}

	@Test
	public void cameraAndLightTransformsCrossJniWithJsr184Semantics() {
		Camera camera = new Camera();
		camera.setPerspective(60.0f, 1.0f, 1.0f, 100.0f);
		Transform cameraTransform = new Transform();
		cameraTransform.postTranslate(1.25f, -2.5f, 3.75f);
		cameraTransform.postRotate(37.0f, 0.0f, 1.0f, 0.0f);

		runtimeStep("camera: set/get transform");
		g3d.setCamera(camera, cameraTransform);
		Transform returnedCameraTransform = new Transform();
		assertSame(camera, g3d.getCamera(returnedCameraTransform));
		assertTransformEquals(cameraTransform, returnedCameraTransform);

		Light light = new Light();
		light.setMode(Light.DIRECTIONAL);
		Transform lightTransform = new Transform();
		lightTransform.postTranslate(-3.0f, 2.0f, 5.0f);
		lightTransform.postRotate(23.0f, 1.0f, 0.0f, 0.0f);

		runtimeStep("light: add/get transform");
		int lightIndex = g3d.addLight(light, lightTransform);
		assertEquals(1, g3d.getLightCount());
		Transform returnedLightTransform = new Transform();
		assertSame(light, g3d.getLight(lightIndex, returnedLightTransform));
		assertDirectionalLightEquivalent(lightTransform, returnedLightTransform);

		Transform replacementTransform = new Transform();
		replacementTransform.postTranslate(0.5f, 1.5f, -2.5f);
		replacementTransform.postRotate(11.0f, 0.0f, 0.0f, 1.0f);

		runtimeStep("light: set/get replacement transform");
		g3d.setLight(lightIndex, light, replacementTransform);
		Transform returnedReplacement = new Transform();
		assertSame(light, g3d.getLight(lightIndex, returnedReplacement));
		assertDirectionalLightEquivalent(replacementTransform, returnedReplacement);
	}

	@Test
	public void translatedGraphicsTargetPreservesViewportAndClearOutput() {
		Image translatedImage = Image.createImage(SIZE, SIZE);
		Graphics translatedGraphics = translatedImage.getGraphics();
		fillImage(translatedGraphics);
		translatedGraphics.translate(5, 7);
		int bindOffsetX = translatedGraphics.getTranslateX();
		int bindOffsetY = translatedGraphics.getTranslateY();
		int initialClipX = translatedGraphics.getClipX();
		int initialClipY = translatedGraphics.getClipY();
		int initialClipWidth = translatedGraphics.getClipWidth();
		int initialClipHeight = translatedGraphics.getClipHeight();
		Background background = createBackground(BACKGROUND_ARGB);

		runtimeStep("graphics target: bind translated target");
		g3d.bindTarget(translatedGraphics, true,
				Graphics3D.TRUE_COLOR);
		try {
			assertSame(translatedGraphics, g3d.getTarget());
			assertEquals(initialClipX, g3d.getViewportX());
			assertEquals(initialClipY, g3d.getViewportY());
			assertEquals(initialClipWidth, g3d.getViewportWidth());
			assertEquals(initialClipHeight, g3d.getViewportHeight());

			g3d.setViewport(2, 3, 10, 10);
			assertEquals(2, g3d.getViewportX());
			assertEquals(3, g3d.getViewportY());
			assertEquals(10, g3d.getViewportWidth());
			assertEquals(10, g3d.getViewportHeight());

			// The Graphics origin is captured by bindTarget. Later translation
			// must not move the M3G viewport or its physical bitmap position.
			translatedGraphics.translate(100, 100);
			assertEquals(2, g3d.getViewportX());
			assertEquals(3, g3d.getViewportY());
			runtimeStep("graphics target: clear translated viewport");
			g3d.clear(background);
		} finally {
			runtimeStep("graphics target: release translated target");
			g3d.releaseTarget();
		}

		int translatedCenterX = bindOffsetX + 2 + 5;
		int translatedCenterY = bindOffsetY + 3 + 5;
		assertEquals(BACKGROUND_ARGB & RGB_MASK,
				readPixel(translatedImage, translatedCenterX, translatedCenterY) & RGB_MASK);
		assertEquals(0x00FFFFFF, readPixel(translatedImage, 0, 0) & RGB_MASK);

		Image clippedImage = Image.createImage(SIZE, SIZE);
		Graphics clippedGraphics = clippedImage.getGraphics();
		fillImage(clippedGraphics);
		clippedGraphics.setClip(8, 8, 12, 12);

		runtimeStep("graphics target: bind clipped target");
		g3d.bindTarget(clippedGraphics, true,
				Graphics3D.TRUE_COLOR);
		try {
			g3d.setViewport(0, 0, 20, 20);
			runtimeStep("graphics target: clear clipped viewport");
			g3d.clear(background);
		} finally {
			runtimeStep("graphics target: release clipped target");
			g3d.releaseTarget();
		}

		assertEquals(BACKGROUND_ARGB & RGB_MASK,
				readPixel(clippedImage, 9, 9) & RGB_MASK);
		assertEquals(0x00FFFFFF, readPixel(clippedImage, 4, 4) & RGB_MASK);
	}

	@Test
	public void immediateRenderingExecutesOn64BitNativeBackend() {
		TriangleFixture triangle = createTriangleFixture();
		Camera camera = new Camera();
		camera.setPerspective(60.0f, 1.0f, 1.0f, 20.0f);
		Background background = createBackground(BACKGROUND_ARGB);
		Image image = Image.createImage(SIZE, SIZE);

		runtimeStep("immediate: bind target");
		g3d.bindTarget(image.getGraphics(), true,
				Graphics3D.TRUE_COLOR | Graphics3D.OVERWRITE);
		try {
			runtimeStep("immediate: set camera");
			g3d.setCamera(camera, null);
			runtimeStep("immediate: clear");
			g3d.clear(background);
			runtimeStep("immediate: render triangle");
			g3d.render(triangle.vertices, triangle.indices,
					triangle.appearance, null);
		} finally {
			runtimeStep("immediate: release target");
			g3d.releaseTarget();
		}

		runtimeStep("immediate: verify rendered pixels");
		assertRenderedCenter(image);
	}

	@Test
	public void highResolutionGraphicsTargetKeepsLogicalViewportAndPhysicalRaster() {
		final int factor = 3;
		Image hd = Image.createDisplayTarget(48, 40, factor);
		Graphics graphics = hd.getGraphics();
		graphics.setClip(4, 5, 20, 17);
		Background first = createBackground(0xff163047);
		Background second = createBackground(0xff78293a);

		g3d.bindTarget(graphics, true, Graphics3D.TRUE_COLOR);
		try {
			assertEquals(4, g3d.getViewportX());
			assertEquals(5, g3d.getViewportY());
			assertEquals(20, g3d.getViewportWidth());
			assertEquals(17, g3d.getViewportHeight());
			g3d.clear(first);

			g3d.setViewport(7, 8, 10, 9);
			assertEquals(7, g3d.getViewportX());
			assertEquals(8, g3d.getViewportY());
			assertEquals(10, g3d.getViewportWidth());
			assertEquals(9, g3d.getViewportHeight());
			g3d.clear(second);
		} finally {
			g3d.releaseTarget();
		}

		assertEquals(0xff78293a & RGB_MASK,
				hd.getBitmap().getPixel(10 * factor, 11 * factor) & RGB_MASK);
		assertEquals(0xff163047 & RGB_MASK,
				hd.getBitmap().getPixel(5 * factor, 6 * factor) & RGB_MASK);
		assertEquals(0x00ffffff,
				hd.getBitmap().getPixel(0, 0) & RGB_MASK);

		for (int scale : new int[]{2, 5}) verifyTranslatedHdViewport(scale);

		// Rebinding an ordinary MIDlet image must not retain the HD scale.
		Image normal = Image.createImage(32, 24);
		g3d.bindTarget(normal.getGraphics(), true, Graphics3D.TRUE_COLOR);
		try {
			g3d.setViewport(2, 3, 8, 9);
			assertEquals(2, g3d.getViewportX());
			assertEquals(3, g3d.getViewportY());
			assertEquals(8, g3d.getViewportWidth());
			assertEquals(9, g3d.getViewportHeight());
		} finally {
			g3d.releaseTarget();
		}
	}


    private void verifyTranslatedHdViewport(int scale) {
        Image image = Image.createDisplayTarget(40, 36, scale);
        Graphics graphics = image.getGraphics();
        graphics.translate(3, 4);
        graphics.setClip(2, 3, 12, 10);
        Background color = createBackground(0xff2e4761);
        try {
            g3d.bindTarget(graphics, true, Graphics3D.TRUE_COLOR);
            try {
                assertEquals(2, g3d.getViewportX());
                assertEquals(3, g3d.getViewportY());
                assertEquals(12, g3d.getViewportWidth());
                assertEquals(10, g3d.getViewportHeight());

                g3d.setViewport(3, 4, 6, 5);
                assertEquals(3, g3d.getViewportX());
                assertEquals(4, g3d.getViewportY());
                graphics.translate(5, 5);
                assertEquals(3, g3d.getViewportX());
                assertEquals(4, g3d.getViewportY());
                g3d.clear(color);
            } finally {
                g3d.releaseTarget();
            }
            // The target clip and viewport remain in guest coordinates,
            // while the native backing bitmap uses physical device pixels.
            assertEquals(0x2e4761, image.getBitmap().getPixel(
                    9 * scale, 10 * scale) & RGB_MASK);
            assertEquals(0xffffff, image.getBitmap().getPixel(0, 0) & RGB_MASK);
        } finally {
            image.getBitmap().recycle();
        }
    }

	@Test
	public void unscaledSpriteKeepsLogicalSizeAcrossTargetRebinds() {
		byte[] red = new byte[8 * 6 * 3];
		for (int i = 0; i < red.length; i += 3) red[i] = (byte) 255;
		Sprite3D sprite = new Sprite3D(false, new Image2D(Image2D.RGB, 8, 6, red),
				new Appearance());
		sprite.setTranslation(0, 0, -4);
		Camera camera = new Camera();
		camera.setPerspective(60.0f, 1.0f, 1.0f, 20.0f);
		World world = new World();
		world.addChild(camera);
		world.addChild(sprite);
		world.setActiveCamera(camera);
		world.setBackground(createBackground(BACKGROUND_ARGB));

		for (int scale : new int[]{1, 3, 1}) {
			Image target = Image.createDisplayTarget(SIZE, SIZE, scale);
			try {
				g3d.bindTarget(target.getGraphics(), true,
						Graphics3D.TRUE_COLOR | Graphics3D.OVERWRITE);
				try {
					g3d.render(world);
				} finally {
					g3d.releaseTarget();
				}
				int redCount = 0;
				for (int y = 0; y < SIZE; y++) {
					for (int x = 0; x < SIZE; x++) {
						if ((target.getLogicalPixel(x, y) & RGB_MASK) == 0xFF0000) redCount++;
					}
				}
				assertEquals("Unscaled sprite guest area at " + scale + "x", 8 * 6, redCount);
			} finally {
				target.getBitmap().recycle();
			}
		}
	}

	@Test
	public void image2DTargetClearRoundTripsThroughBackgroundRendering() {
		Image2D target = new Image2D(Image2D.RGB, SIZE, SIZE);
		Background clearBackground = createBackground(BACKGROUND_ARGB);

		runtimeStep("image2d probe: bind RGB target");
		g3d.bindTarget(target, true, Graphics3D.TRUE_COLOR);
		try {
			g3d.setViewport(0, 0, SIZE, SIZE);
			runtimeStep("image2d probe: clear RGB target");
			g3d.clear(clearBackground);
		} finally {
			runtimeStep("image2d probe: release RGB target");
			g3d.releaseTarget();
		}
		assertEquals(null, g3d.getTarget());

		// Image2D has no public pixel getter. Sample the released target through
		// the JSR-184 background-image path into a public lcdui.Image instead.
		Background imageBackground = new Background();
		imageBackground.setImage(target);
		imageBackground.setImageMode(Background.BORDER, Background.BORDER);
		Camera camera = new Camera();
		camera.setPerspective(60.0f, 1.0f, 1.0f, 20.0f);
		World world = new World();
		world.setBackground(imageBackground);
		world.addChild(camera);
		world.setActiveCamera(camera);

		Image output = Image.createImage(SIZE, SIZE);
		runtimeStep("image2d probe: render target as background");
		g3d.bindTarget(output.getGraphics(), true,
				Graphics3D.TRUE_COLOR | Graphics3D.OVERWRITE);
		try {
			g3d.render(world);
		} finally {
			runtimeStep("image2d probe: release sampled target");
			g3d.releaseTarget();
		}

		assertEquals(BACKGROUND_ARGB & RGB_MASK,
				readPixel(output, SIZE / 2, SIZE / 2) & RGB_MASK);
	}

	@Test
	public void retainedMorphingWorldAndPickingExecuteOn64BitNativeBackend() {
		TriangleFixture triangle = createTriangleFixture();
		Camera camera = new Camera();
		camera.setPerspective(60.0f, 1.0f, 1.0f, 20.0f);
		Background background = createBackground(BACKGROUND_ARGB);

		VertexBuffer morphTarget = createVertexBuffer(new short[]{
				-2, -1, -4,
				 2, -1, -4,
				 0,  2, -4
		});
		MorphingMesh morphingMesh = new MorphingMesh(
				triangle.vertices,
				new VertexBuffer[]{morphTarget},
				triangle.indices,
				triangle.appearance);
		morphingMesh.setWeights(new float[]{0.25f});
		float[] returnedWeights = new float[1];
		morphingMesh.getWeights(returnedWeights);
		assertEquals(0.25f, returnedWeights[0], EPSILON);
		assertEquals(1, morphingMesh.getMorphTargetCount());
		assertSame(morphTarget, morphingMesh.getMorphTarget(0));

		World world = new World();
		world.setBackground(background);
		world.addChild(camera);
		world.addChild(morphingMesh);
		world.setActiveCamera(camera);

		runtimeStep("retained: pick world");
		assertTrue(world.pick(-1,
				0.0f, 0.0f, 0.0f,
				0.0f, 0.0f, -1.0f,
				null));

		Image image = Image.createImage(SIZE, SIZE);
		runtimeStep("retained: bind target");
		g3d.bindTarget(image.getGraphics(), true,
				Graphics3D.TRUE_COLOR | Graphics3D.OVERWRITE);
		try {
			runtimeStep("retained: render world");
			g3d.render(world);
		} finally {
			runtimeStep("retained: release target");
			g3d.releaseTarget();
		}

		runtimeStep("retained: verify rendered pixels");
		assertRenderedCenter(image);
	}

	@Test
	public void objectReferenceArraysAndDuplicateRoundTripThroughJni() {
		Group root = new Group();
		Group child = new Group();
		Object rootMarker = new Object();
		Object childMarker = new Object();
		root.setUserObject(rootMarker);
		child.setUserObject(childMarker);
		root.addChild(child);

		runtimeStep("object3d: count references");
		int referenceCount = root.getReferences(null);
		assertTrue(referenceCount > 0);

		Object3D[] references = new Object3D[referenceCount];
		runtimeStep("object3d: populate references");
		assertEquals(referenceCount, root.getReferences(references));
		assertContainsSame(child, references);

		runtimeStep("object3d: duplicate subtree");
		Group duplicate = (Group) root.duplicate();
		assertNotSame(root, duplicate);
		assertSame(rootMarker, duplicate.getUserObject());
		assertEquals(1, duplicate.getChildCount());

		Node duplicateChild = duplicate.getChild(0);
		assertNotSame(child, duplicateChild);
		assertSame(childMarker, duplicateChild.getUserObject());
	}

	@Test
	public void mutableImage2DTargetLifecycleIsStable() {
		/*
		 * JSR-184 exposes Image2D mutation but no pixel readback method. This
		 * stable test therefore proves the public target lifecycle and metadata;
		 * the optional render probe above proves clear visibility when the hosted
		 * renderer can execute the background path.
		 */
		Background background = createBackground(0xFF224466);

		for (int format : new int[]{Image2D.RGB, Image2D.RGBA}) {
			Image2D target = new Image2D(format, 32, 32);
			assertTrue(target.isMutable());
			assertEquals(format, target.getFormat());

			runtimeStep("image2d: bind " + format + " target");
			g3d.bindTarget(target, true, Graphics3D.TRUE_COLOR);
			try {
				assertSame(target, g3d.getTarget());
				g3d.setViewport(1, 2, 24, 23);
				assertEquals(1, g3d.getViewportX());
				assertEquals(2, g3d.getViewportY());
				runtimeStep("image2d: clear " + format + " target");
				g3d.clear(background);
			} finally {
				runtimeStep("image2d: release " + format + " target");
				g3d.releaseTarget();
			}
			assertEquals(null, g3d.getTarget());
		}
	}

	@Test
	public void rejectsInvalidBindTargetHintsAtPublicApiBoundary() {
		Graphics target = Image.createImage(SIZE, SIZE).getGraphics();
		int invalidHints = Graphics3D.TRUE_COLOR | (1 << 30);

		try {
			g3d.bindTarget(target, true, invalidHints);
			fail("Expected invalid bindTarget hints to be rejected");
		} catch (IllegalArgumentException expected) {
			assertEquals(null, g3d.getTarget());
		}
	}

	@Test
	public void rejectsImmutableAndUnsupportedImage2DTargetsAtPublicApiBoundary() {
		// These are intentionally public-API boundary checks. Graphics3D rejects
		// them before JNI, so this test does not claim native-path coverage.
		Image2D immutable = new Image2D(Image2D.RGB, 1, 1, new byte[]{0, 0, 0});
		assertFalse(immutable.isMutable());
		assertIllegalImage2DTarget(immutable);

		Image2D unsupportedFormat = new Image2D(Image2D.LUMINANCE, 1, 1);
		assertTrue(unsupportedFormat.isMutable());
		assertIllegalImage2DTarget(unsupportedFormat);
	}

	private void assertIllegalImage2DTarget(Image2D target) {
		try {
			g3d.bindTarget(target, true, Graphics3D.TRUE_COLOR);
			fail("Expected Image2D target rejection");
		} catch (IllegalArgumentException expected) {
			assertEquals(null, g3d.getTarget());
		}
	}

	private void cleanupContext() {
		if (g3d == null) {
			return;
		}
		if (g3d.getTarget() != null) {
			g3d.releaseTarget();
		}
		g3d.resetLights();
		g3d.setCamera(null, null);
	}

	private static TriangleFixture createTriangleFixture() {
		VertexBuffer vertices = createVertexBuffer(new short[]{
				-2, -2, -4,
				 2, -2, -4,
				 0,  2, -4
		});
		TriangleStripArray indices = new TriangleStripArray(0, new int[]{3});
		Appearance appearance = new Appearance();
		PolygonMode polygonMode = new PolygonMode();
		polygonMode.setCulling(PolygonMode.CULL_NONE);
		appearance.setPolygonMode(polygonMode);
		return new TriangleFixture(vertices, indices, appearance);
	}

	private static VertexBuffer createVertexBuffer(short[] positionValues) {
		VertexArray positions = new VertexArray(3, 3, 2);
		positions.set(0, 3, positionValues);

		VertexArray colors = new VertexArray(3, 4, 1);
		colors.set(0, 3, new byte[]{
				(byte) 0xFF, 0, 0, (byte) 0xFF,
				(byte) 0xFF, 0, 0, (byte) 0xFF,
				(byte) 0xFF, 0, 0, (byte) 0xFF
		});

		VertexBuffer vertices = new VertexBuffer();
		vertices.setPositions(positions, 1.0f, null);
		vertices.setColors(colors);
		return vertices;
	}

	private static Background createBackground(int argb) {
		Background background = new Background();
		background.setColor(argb);
		background.setColorClearEnable(true);
		background.setDepthClearEnable(true);
		return background;
	}

	private static void fillImage(Graphics graphics) {
		graphics.setColor(0x00FFFFFF);
		graphics.fillRect(0, 0, SIZE, SIZE);
	}

	private static void assertTransformEquals(Transform expected, Transform actual) {
		float[] expectedValues = new float[16];
		float[] actualValues = new float[16];
		expected.get(expectedValues);
		actual.get(actualValues);
		assertArrayEquals(expectedValues, actualValues, EPSILON);
	}

	private static void assertDirectionalLightEquivalent(
			Transform expected, Transform actual) {
		float[] expectedDirection = {0.0f, 0.0f, -1.0f, 0.0f};
		float[] actualDirection = {0.0f, 0.0f, -1.0f, 0.0f};
		expected.transform(expectedDirection);
		actual.transform(actualDirection);
		normalizeDirection(expectedDirection);
		normalizeDirection(actualDirection);
		assertArrayEquals(expectedDirection, actualDirection, EPSILON);
	}

	private static void normalizeDirection(float[] direction) {
		float length = (float) Math.sqrt(
				direction[0] * direction[0]
						+ direction[1] * direction[1]
						+ direction[2] * direction[2]);
		assertTrue(length > 0.0f);
		direction[0] /= length;
		direction[1] /= length;
		direction[2] /= length;
		direction[3] = 0.0f;
	}

	private static void assertContainsSame(Object3D expected, Object3D[] actual) {
		for (Object3D candidate : actual) {
			if (candidate == expected) {
				return;
			}
		}
		throw new AssertionError("Expected Object3D reference was not returned");
	}

	private static void assertRenderedCenter(Image image) {
		int center = readPixel(image, SIZE / 2, SIZE / 2) & RGB_MASK;
		int corner = readPixel(image, 1, 1) & RGB_MASK;
		assertEquals(BACKGROUND_ARGB & RGB_MASK, corner);
		assertNotEquals(BACKGROUND_ARGB & RGB_MASK, center);
	}

	private static int readPixel(Image image, int x, int y) {
		int[] pixel = new int[1];
		image.getRGB(pixel, 0, 1, x, y, 1, 1);
		return pixel[0];
	}

	private static void runtimeStep(String step) {
		Log.i(TAG, step);
	}

	/**
	 * The instrumentation APK has its own native-library search path. M3G is a
	 * target-APK library, so load the target copies explicitly before the first
	 * guest class initializes. Production code continues to use
	 * {@code System.loadLibrary("javam3g")} from the guest API.
	 */
	static synchronized void loadTargetNativeLibraries() {
		Context target = InstrumentationRegistry.getInstrumentation().getTargetContext();
		try {
			File nativeDirectory = targetNativeDirectory(target);
			System.load(new File(nativeDirectory, "libc++_shared.so").getAbsolutePath());
			System.load(new File(nativeDirectory, "libjavam3g.so").getAbsolutePath());
		} catch (IOException | UnsatisfiedLinkError error) {
			throw new AssertionError(
					"Unable to load M3G libraries from the target APK: "
							+ target.getApplicationInfo().sourceDir,
					error);
		}
	}

	private static File targetNativeDirectory(Context target) throws IOException {
		File packagedDirectory = new File(target.getApplicationInfo().nativeLibraryDir);
		if (new File(packagedDirectory, "libc++_shared.so").isFile()
				&& new File(packagedDirectory, "libjavam3g.so").isFile()) {
			return packagedDirectory;
		}
		String targetAbi = targetAbi(target);
		File extractedDirectory = new File(
				new File(target.getCodeCacheDir(), "m3g-runtime-test-native"), targetAbi);
		if (!extractedDirectory.isDirectory() && !extractedDirectory.mkdirs()) {
			throw new IOException("Unable to create " + extractedDirectory);
		}
		extractNativeLibrary(target.getApplicationInfo().sourceDir, extractedDirectory,
				targetAbi, "libc++_shared.so");
		extractNativeLibrary(target.getApplicationInfo().sourceDir, extractedDirectory,
				targetAbi, "libjavam3g.so");
		return extractedDirectory;
	}

	private static String targetAbi(Context target) throws IOException {
		String directoryName = new File(target.getApplicationInfo().nativeLibraryDir).getName();
		switch (directoryName) {
			case "arm64":
			case "arm64-v8a":
				return "arm64-v8a";
			case "arm":
			case "armeabi-v7a":
				return "armeabi-v7a";
			case "x86_64":
				return "x86_64";
			case "x86":
				return "x86";
			default:
				throw new IOException("Unable to infer target ABI from "
						+ target.getApplicationInfo().nativeLibraryDir);
		}
	}

	private static void extractNativeLibrary(String apkPath, File destinationDirectory,
			String targetAbi, String libraryName) throws IOException {
		try (ZipFile apk = new ZipFile(apkPath)) {
			ZipEntry library = findNativeEntry(apk, targetAbi, libraryName);
			if (library == null) {
				throw new IOException("Missing target native library " + libraryName
						+ " for ABI " + targetAbi);
			}
			File destination = new File(destinationDirectory, libraryName);
			try (InputStream input = apk.getInputStream(library);
					FileOutputStream output = new FileOutputStream(destination)) {
				byte[] buffer = new byte[8192];
				for (int read; (read = input.read(buffer)) != -1; ) {
					output.write(buffer, 0, read);
				}
			}
		}
	}

	private static ZipEntry findNativeEntry(ZipFile apk, String targetAbi, String libraryName) {
		String expectedPath = "lib/" + targetAbi + "/" + libraryName;
		Enumeration<? extends ZipEntry> entries = apk.entries();
		while (entries.hasMoreElements()) {
			ZipEntry entry = entries.nextElement();
			if (expectedPath.equals(entry.getName())) {
				return entry;
			}
		}
		return null;
	}

	private static final class TriangleFixture {
		final VertexBuffer vertices;
		final TriangleStripArray indices;
		final Appearance appearance;

		TriangleFixture(VertexBuffer vertices,
						TriangleStripArray indices,
						Appearance appearance) {
			this.vertices = vertices;
			this.indices = indices;
			this.appearance = appearance;
		}
	}
}
