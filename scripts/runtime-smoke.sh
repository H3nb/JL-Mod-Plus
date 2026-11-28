#!/usr/bin/env bash
# SPDX-License-Identifier: Apache-2.0
set -euo pipefail

trap 'adb logcat -d -v threadtime > runtime-logcat.txt 2>&1 || true' EXIT

# Prevent Android's first-use immersive-mode prompt from taking focus during UI tests.
adb shell settings put secure immersive_mode_confirmations confirmed

selectors=(
  'javax.microedition.lcdui.graphics.AmbientColorSamplerTest'
  'javax.microedition.lcdui.GraphicsArgumentValidationTest'
  'javax.microedition.lcdui.PaintBufferPoolTest'
  'javax.microedition.lcdui.GraphicsCanvasStateTest#replacementClipNeverExposesPaddedBackingAndHandlesOverflow'
  'javax.microedition.lcdui.MutableImageScaleCompatibilityTest#invalidArrayReadAndWriteDoNotPartiallyModifyPixels'
  'javax.microedition.lcdui.MutableImageScaleCompatibilityTest#siemensTwoBitPixelsRoundTrip'
  'javax.microedition.lcdui.InternalResolutionGraphicsTest#renderTargetSnapshotCapturesTranslationAndLogicalContent'
  'javax.microedition.lcdui.InternalResolutionGraphicsTest#translatedCopyAreaKeepsOverlappingPixelsAndIntegerAnchor'
  'javax.microedition.lcdui.InternalResolutionGraphicsTest#flushIntersectsLogicalSourceAndDestinationBeforeScaling'
  'javax.microedition.lcdui.MutableImageScaleCompatibilityTest#immutableAndOversizedRgbImagesRejectInvalidOperations'
  'javax.microedition.lcdui.BitmapUpscalingGraphicsTest#evenMmpxCompositionMatchesFullReconstruction'
  'com.nokia.mid.ui.DirectGraphicsRenderingTest#invalidPaddedReadbackLeavesBothArrayTypesUnchanged'
  'com.nokia.mid.ui.DirectGraphicsRenderingTest#packedReadbackValidatesAllColumnsAndMaskBeforeWriting'
  'com.nokia.mid.ui.DirectGraphicsRenderingTest#shortPixelDrawHonorsTransparencyFlag'
  'javax.microedition.lcdui.overlay.DiagnosticTextRenderingTest'
  'javax.microedition.media.MediaBoundaryRuntimeTest'
  'io.github.h3nb.jlmodplus.mmapi.camera.CameraCallTest'
  'io.github.h3nb.jlmodplus.mmapi.camera.CameraCapturePlayerTest'
  'io.github.h3nb.jlmodplus.mmapi.camera.CameraSnapshotEncoderTest'
  'io.github.h3nb.jlmodplus.librarydb.LibraryDatabaseAndroidTest'
  'io.github.h3nb.jlmodplus.crashes.CrashReportsComposeTest'
  'io.github.h3nb.jlmodplus.crashes.DiagnosticBundleStoreRuntimeTest'
  'io.github.h3nb.jlmodplus.config.PresetAuthorityIpcRuntimeTest#staleRuntimeIdentityCannotModifyReplacementApp'
  'io.github.h3nb.jlmodplus.memory.MemoryIpcRuntimeTest#missingRuntimeCompletionCarriesStructuredReason'
  'io.github.h3nb.jlmodplus.applist.LibraryViewportNavigationTest'
  'io.github.h3nb.jlmodplus.applist.LibraryIconRefreshTest'
  'io.github.h3nb.jlmodplus.applist.LibraryIconNormalizationTest'
  'io.github.h3nb.jlmodplus.applist.LibraryNotificationsTest'
  'io.github.h3nb.jlmodplus.applist.LibraryComposeTest#compactHeightAppActionsKeepLastActionReachable'
  'io.github.h3nb.jlmodplus.applist.LibraryComposeTest#largeFontCompactHeightActionsKeepDeleteReachable'
  'io.github.h3nb.jlmodplus.applist.LibraryComposeTest#controllerNavigationTracksResizedActionGridColumns'
  'io.github.h3nb.jlmodplus.applist.LibraryComposeTest#librarySheetsUseSameNeutralTileSurfaceInBothThemes'
  'io.github.h3nb.jlmodplus.applist.LibraryComposeTest#searchKeepsScopeToolbarAtTheSamePosition'
  'io.github.h3nb.jlmodplus.applist.LibraryComposeTest#tappingHeaderGapDoesNotOpenCoveredAppAndDraggingStillScrolls'
  'io.github.h3nb.jlmodplus.config.ConfigComposeTest#quickRenderResolutionEditsValueWithoutOpeningAnotherPage'
  'io.github.h3nb.jlmodplus.config.ConfigComposeTest#resetSystemPropertiesChangesOnlyDraftUntilSave'
  'io.github.h3nb.jlmodplus.config.ControlSkinArchiveTest'
  'io.github.h3nb.jlmodplus.config.ControlSkinStoreTest#conflictingNamesAndTraversalAreRefused'
  'io.github.h3nb.jlmodplus.config.ControlSkinStoreTest#invalidImageHasTypedValidationFailure'
  'javax.microedition.shell.RuntimeHostViewThemeTest'
  'io.github.h3nb.jlmodplus.applist.LibraryComposeTest#selectionSurvivesFilteredProjectionUntilAppLeavesLibrary'
  'io.github.h3nb.jlmodplus.applist.LibraryComposeTest#twentyThousandAppsRemainVirtualizedInListAndGrid'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#selectedCollectionRestoresAndBackReturnsToAllApps'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#searchInCollectionOnlyShowsItsMembersAndRestoresBrowsing'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#collectionRouteDoesNotCrossLibraryWorkdirWithReusedDatabaseId'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#selectingQuickViewInsideCollectionReturnsToAllApps'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#collectionMembershipEditorRemainsVisibleAcrossLibraryLayoutChange'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#collectionDialogConsumesControllerActionsAndBackBeforeLibrary'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#collectionSelectionBackExitsSelectionBeforeLeavingCollection'
  'io.github.h3nb.jlmodplus.config.ConfigActivityComposeSmokeTest#failedBackSaveKeepsInstalledConfigEditorOpenUntilRetrySucceeds'
  'io.github.h3nb.jlmodplus.config.ConfigActivityComposeSmokeTest#failedPauseSaveKeepsUnsavedFormOnResume'
  'io.github.h3nb.jlmodplus.filepicker.FilePickerComposeTest#wideGridUsesTheSameFileSelectionActionsAsCompactList'
  'io.github.h3nb.jlmodplus.filepicker.FilePickerComposeTest#compactLargeTextPickerKeepsPrimaryActionsReachable'
  'io.github.h3nb.jlmodplus.filepicker.FilePickerComposeTest#hostHandlesSystemBackFromInitialSubfolder'
  'io.github.h3nb.jlmodplus.filepicker.FilePickerIntentContractTest#resultContractDeduplicatesPathsAndPreservesContentUris'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#collectionSelectionShowsCheckboxesSelectAllAndContextualBulkActions'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#collectionSelectionBulkRemoveUsesCurrentCollection'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#collectionLongPressRemoveKeepsCurrentCollectionContextAfterDialogDismiss'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#collectionPickerSearchReturnsToFirstResultAfterDeepScroll'
  'io.github.h3nb.jlmodplus.applist.LibraryCollectionsNavigationTest#collectionManageAppsShowsPendingDesiredStateAndSerializesRowMutation'
  'io.github.h3nb.jlmodplus.installer.InstallerComposeTest#compactHeightConfirmationScrollsToAllActions'
  'io.github.h3nb.jlmodplus.installer.InstallerComposeTest#recoveryActionsRemainReachableInShortWindowWithLargeText'
  'io.github.h3nb.jlmodplus.installer.InstallerComposeTest#successWarningExpandsDetailsAndKeepsActionsReachable'
  'io.github.h3nb.jlmodplus.installer.InstallerComposeTest#bulkFooterActionsRemainReachableInShortWindowWithLargeText'
  'io.github.h3nb.jlmodplus.installer.InstallerComposeTest#bulkPreparationFailureSeparatesLocalizedMessageFromDiagnosticDetail'
  'io.github.h3nb.jlmodplus.installer.RuntimeStorageLeaseInstrumentedTest#bundleReservationReportsOccupiedStorageAndReleasesEarlierLeases'
  'io.github.h3nb.jlmodplus.memory.MemoryEditorAdaptiveComposeTest'
  'io.github.h3nb.jlmodplus.memory.MemoryEditorPeekComposeTest'
  'io.github.h3nb.jlmodplus.memory.MemoryEditorOverlayComposeTest'
  'io.github.h3nb.jlmodplus.memory.MemoryScriptsComposeTest'
  'io.github.h3nb.jlmodplus.memory.MemoryScriptBuilderTest'
  'io.github.h3nb.jlmodplus.memory.MemoryRecipeInstrumentedTest'
  'io.github.h3nb.jlmodplus.ui.AdaptiveDialogComposeTest#shortLargeTextDialogKeepsActionsVisibleAndBodyScrollable'
  'io.github.h3nb.jlmodplus.ui.AdaptiveDialogComposeTest#largeTextFontFormCanReachItsLastFieldAndConfirm'
  'io.github.h3nb.jlmodplus.settings.SettingsComposeTest#compactHeightLanguageDialogUsesAdaptiveScrollableBounds'
  'javax.microedition.shell.RuntimeMenuComposeTest#compactHeightBackMenuKeepsLastActionReachable'
  'javax.microedition.shell.RuntimeMenuComposeTest#runtimeDialogPreservesInheritedHiddenSystemBars'
  'javax.microedition.shell.RuntimeMenuComposeTest#restartConfirmationIsRequiredBeforeRelaunch'
  'javax.microedition.shell.RuntimeMenuComposeTest#controllerNavigatesMidletDialogAndActivatesFocusedEntry'
  'io.github.h3nb.jlmodplus.crashes.CrashRuntimeIsolationTest#repeatedRemoteSessionCrashesKeepMainProcessAndPersistExactReports'
  'io.github.h3nb.jlmodplus.crashes.CrashRuntimeIsolationTest#launchingDifferentMidletReplacesBackgroundRuntimeWithoutCrashOrGuestTeardown'
  'io.github.h3nb.jlmodplus.crashes.CrashRuntimeIsolationTest#hungUserExitReturnsToLibraryAndTerminatesWithoutCrashReport'
  'io.github.h3nb.jlmodplus.crashes.ProcessExitRuntimeTest#abruptRemoteSigkillDoesNotBecomeAFatalReport'
  'io.github.h3nb.jlmodplus.crashes.ProcessExitRuntimeTest#newerNonfatalEvidenceStaysQueryableWithoutHidingFatalNotice'
  'io.github.h3nb.jlmodplus.runtime.EmulatorShutdownOrderTest'
  'io.github.h3nb.jlmodplus.crashes.RuntimeShutdownFixtureTest#cleanupWithoutCommittedOwnershipDoesNotTouchState'
  'io.github.h3nb.jlmodplus.crashes.RuntimeShutdownFixtureTest#earlySetupCleanupRestoresPreferenceAndPreservesUnrelatedRuntime'
  'io.github.h3nb.jlmodplus.crashes.RuntimeShutdownFixtureTest#failedPreferenceRestorationPreservesOwnedFixtureForRetry'
)

# EGL display/context ownership needs its own instrumentation process: EGL teardown
# must not affect Canvas/Compose tests running in the main batch.
gles_selectors=(
  'io.github.h3nb.jlmodplus.micro3d.EnvironmentTextureGlesTest'
  'io.github.h3nb.jlmodplus.micro3d.Micro3dInternalResolutionTest#independentRenderContextsSurviveOtherRendererResize'
  'io.github.h3nb.jlmodplus.micro3d.Micro3dInternalResolutionTest#retainedRendererRefreshesAfterBackingResize'
  'io.github.h3nb.jlmodplus.micro3d.Micro3dInternalResolutionTest#offscreenTextureTargetResetsThePreviousHdReconstructionScale'
  'javax.microedition.m3g.M3GRuntimeTest#unscaledSpriteKeepsLogicalSizeAcrossTargetRebinds'
  'javax.microedition.m3g.M3GRuntimeTest#interruptedCallerWaitsForNativeOperationAndRetainsInterrupt'
  'com.mexa.opgl.OpglTargetLifecycleTest#releaseWritesOnlyTheBitmapCapturedAtBind'
)

# Tests that mutate process-global/application-global state run in their own instrumentation
# session so their lifecycle side effects cannot contaminate unrelated runtime contracts.
isolated_selectors=(
  'io.github.h3nb.jlmodplus.platform.MidletLocaleRuntimeTest#coldSecondaryProcessReceivesApplicationLocaleAndJavaMeIdentity'
)

./gradlew --daemon --stacktrace --profile \
  -PjlmodRuntimeTestAbi=x86_64 \
  :app:installEmulatorDebug \
  :app:assembleEmulatorDebugAndroidTest

adb shell appops set io.github.h3nb.jlmodplus.debug MANAGE_EXTERNAL_STORAGE allow

mapfile -t test_apks < <(
  find app/build/outputs/apk/androidTest -type f -name '*.apk' -print | sort
)
if (( ${#test_apks[@]} != 1 )); then
  echo "Expected exactly one runtime-smoke test APK; found ${#test_apks[@]}." >&2
  printf '%s\n' "${test_apks[@]}" >&2
  exit 1
fi
adb install -r -t "${test_apks[0]}"

mapfile -t runners < <(
  adb shell pm list instrumentation |
    tr -d '\r' |
    sed -n 's/^instrumentation:\([^ ]*\) (target=io\.github\.h3nb\.jlmodplus\.debug)$/\1/p'
)
if (( ${#runners[@]} != 1 )); then
  echo "Expected exactly one instrumentation runner for the debug app; found ${#runners[@]}." >&2
  printf '%s\n' "${runners[@]}" >&2
  exit 1
fi
runner="${runners[0]}"

mkdir -p ci-artifacts/runtime-smoke
verified_selectors="ci-artifacts/runtime-smoke/selectors.txt"
: > "$verified_selectors"

run_selector_batch() {
  local batch_name="$1"
  shift
  local batch=("$@")
  local selector_arg
  local instrumentation_log="ci-artifacts/runtime-smoke/${batch_name}.txt"

  local IFS=,
  selector_arg="${batch[*]}"

  echo "Running ${#batch[@]} Android runtime contracts in batch: $batch_name."
  if ! adb shell am instrument -w -r -e class "$selector_arg" "$runner" > "$instrumentation_log" 2>&1; then
    cat "$instrumentation_log"
    echo "Instrumentation batch failed: $batch_name." >&2
    exit 1
  fi
  cat "$instrumentation_log"

  python3 scripts/runtime-smoke-results.py \
    --log "$instrumentation_log" --output "$verified_selectors" "${batch[@]}"

}

if [[ "${1:-}" == '--notifications-only' ]]; then
  run_selector_batch notifications-isolated 'io.github.h3nb.jlmodplus.applist.LibraryNotificationsTest'
  exit 0
fi

if [[ "${1:-}" == '--gles-only' ]]; then
  run_selector_batch gles-isolated "${gles_selectors[@]}"
  expected_selector_count=${#gles_selectors[@]}
else
  run_selector_batch main "${selectors[@]}"
  run_selector_batch gles-isolated "${gles_selectors[@]}"
  run_selector_batch locale-isolated "${isolated_selectors[@]}"
  expected_selector_count=$((${#selectors[@]} + ${#gles_selectors[@]} + ${#isolated_selectors[@]}))
fi
if (( $(wc -l < "$verified_selectors") != expected_selector_count )); then
  echo "Runtime-smoke selector evidence is incomplete." >&2
  exit 1
fi
