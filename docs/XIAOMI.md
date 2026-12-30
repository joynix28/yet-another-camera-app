# Ce que l'appli caméra de Xiaomi demande au pilote

*What Xiaomi's own camera app asks the camera driver. Summary in English at the end.*

Observé dans `com.android.camera` 6.7.000480.0 (HyperOS), l'appli installée sur un Xiaomi 15 (« dada »). Ce document décrit des **interfaces** : noms, types et rôles, utiles pour l'interopérabilité. Aucun code, aucune ressource et aucun nom de marque de Xiaomi n'est repris dans cette appli.

## Comment l'appli de Xiaomi est faite

- Elle repose sur **Camera2**, comme n'importe quelle appli. La différence tient à trois choses : des sessions ouvertes avec un mode de fonctionnement privé, des centaines de réglages non documentés, et un service de traitement (« MIVI ») qui finit les photos après coup.
- Elle déclare des autorisations réservées au système (`SYSTEM_CAMERA`, `DEVICE_POWER`…). Une appli installée normalement ne peut pas les obtenir. Shizuku, qui prête les droits de débogage du téléphone, donne `CAMERA`, `SYSTEM_CAMERA` et `DUMP` : assez pour voir les caméras réservées au système et lire `dumpsys media.camera`, qui montre comment une autre appli parle au pilote.
- L'APK sert à tous les téléphones de la marque : les particularités du Xiaomi 15 sont dans le système, pas dans l'APK (le mot « dada » n'y figure pas). C'est pour ça que l'appli contient une **auscultation des caméras** : elle lit sur le téléphone ce que le pilote accepte vraiment.

## Modes de session privés

| Valeur | Usage |
|---|---|
| 32769 (0x8001) | Photo, tous objectifs réunis |
| 32773 (0x8005) | Photo, session normale |
| 36864 (0x9000) | Portrait à deux objectifs |
| 36865 (0x9001) | Pleine définition du capteur |
| 36866 (0x9002) | Traitement Xiaomi, tous objectifs réunis |
| 36869 (0x9005) | Traitement Xiaomi, un objectif |

| 32771 (0x8003) | Manuel |
| 32772 (0x8004) | Vidéo stabilisée |
| 32798 (0x801E) | Vidéo 4K à 120 |
| 32819 (0x8033) | Cinelook |
| 32828 (0x803C) | Vidéo à 60, sans stabilisation |
| 32888 (0x8078) | Vidéo à 120 |
| 33011 (0x80F3) | Pleine définition, traitement normal |
| 36868 (0x9004) | HD |
| 36871 (0x9007) | Pleine définition, réglages manuels |

Android n'interdit pas ces modes aux autres applis : le service caméra ne refuse que les modes négatifs, et c'est le pilote qui répond oui ou non (`checkOperatingMode`, AOSP). Deux autres règles comptent :

- une taille que le téléphone n'annonce pas est ramenée à la plus proche qu'il annonce, sauf si les images sont marquées pour l'encodeur vidéo ou pour Renderscript : alors elle passe telle quelle (`createConfiguredSurface`, AOSP) ;
- un réglage non documenté se lit et s'écrit par son nom, qu'il soit annoncé ou non, si le pilote le connaît.

### Ce que l'appli en fait

*Réglages → Débloquer* pose ces questions au pilote une par une, dans l'appli, sans root ni Shizuku : capteur entier sur chaque objectif, 4K à 60, 8K, 4K à 120, rendus de la marque. Elle regarde ce qui arrive vraiment (une image de la bonne taille, éclairée, avec du détail ; le nombre d'images par seconde ; ce qui change dans l'image) et ne garde que ce qui marche. Rien n'est supposé d'avance.

Avec Shizuku, si l'utilisateur le veut, l'appli lit en plus tous les noms que le pilote connaît, regarde pendant quelques secondes comment l'appareil photo Xiaomi ouvre ses sessions, et commence par ces façons-là. L'assistant qui tourne avec ces droits ne sait faire que les lectures écrites dans `hunt/ShellService.kt`.

## Numéros de rôle des caméras

Lus dans `com.xiaomi.cameraid.role.cameraIds` (une caméra peut avoir plusieurs rôles).

| Rôle | Caméra |
|---|---|
| 0 | main |
| 1 | front |
| 20 | telephoto |
| 21 | ultra wide |
| 22 | macro |
| 23 | periscope |
| 24 | macro 2x |
| 40 | front, second |
| 60 | all lenses, photo |
| 61 | portrait, two lenses |
| 62 | all lenses, video |
| 63 | portrait, ultra wide |
| 65 | portrait, second |
| 66 | three lenses, video |
| 67 | two lenses, video |
| 80 | front, all lenses |
| 81 | portrait, front |
| 100 | virtual, back |
| 101 | virtual, front |
| 300 | offline, back |
| 301 | offline, front |

## Double vidéo

L'appli de Xiaomi ouvre deux caméras séparément et dessine les deux images elle-même ; les numéros peuvent être forcés par `camera.dualvideo.firstid` et `camera.dualvideo.secondid`. YA Camera fait la même chose avec les moyens publics : deux ouvertures, ou une seule session avec deux objectifs physiques quand la caméra principale les réunit.

## Ce que YA Camera en fait

- Rien n'est activé d'office. Au démarrage, l'appli compare une courte liste de réglages (`cam/XiaomiTags.kt`) à ceux que le pilote annonce, et ne propose que ceux-là, dans *Réglages → Laboratoire Xiaomi*.
- Un réglage refusé est abandonné sans planter.

## In English

Xiaomi's app is built on Camera2 with private session modes, several hundred undocumented vendor tags and a system service that finishes photos later. Ordinary apps cannot use the private modes. YA Camera sticks to public sessions, reads which tags the driver announces, and offers the useful ones as switches that are off by default.

## Les 773 réglages, avec leur type

<details><summary>Requête (par image) (258)</summary>

| Nom | Type |
|---|---|
| `com.addParameters.capMode` | Integer |
| `com.mediatek.3afeature.aeMeteringMode` | Byte |
| `com.mediatek.3afeature.aishutCapture` | Integer |
| `com.mediatek.abffeature.abfMode` | Integer |
| `com.mediatek.control.capture.early.notification.trigger` | Integer |
| `com.mediatek.control.capture.flipmode` | Integer |
| `com.mediatek.control.capture.highQualityYuv` | Integer |
| `com.mediatek.control.capture.hintForIspFrameCount` | Integer |
| `com.mediatek.control.capture.hintForIspFrameIndex` | Integer |
| `com.mediatek.control.capture.hintForIspFrameTuningIndex` | Long |
| `com.mediatek.control.capture.hintForIspTuning` | Integer |
| `com.mediatek.control.capture.inSensorZoom.mode` | Integer |
| `com.mediatek.control.capture.ispTuningRequest` | Byte |
| `com.mediatek.control.capture.packedRaw.enable` | Integer |
| `com.mediatek.control.capture.packedRaw.support` | Integer |
| `com.mediatek.control.capture.processRaw.enable` | Integer |
| `com.mediatek.control.capture.remosaicenable` | [I |
| `com.mediatek.control.capture.singleYuvNr` | Integer |
| `com.mediatek.cshotfeature.capture` | Integer |
| `com.mediatek.ispfeature.controlContrastLevel` | Integer |
| `com.mediatek.ispfeature.controlEdgeLevel` | Integer |
| `com.mediatek.ispfeature.controlHueLevel` | Integer |
| `com.mediatek.ispfeature.controlSaturationLevel` | Integer |
| `com.mediatek.ispfeature.controlShadowLevel` | Integer |
| `com.mediatek.ispfeature.controlTemperatureLevel` | Integer |
| `com.mediatek.ispfeature.controlTextureLevel` | Integer |
| `com.mediatek.mfnrfeature.dozipwithbss` | Integer |
| `com.qti.stats.internal.perFrame.AEBracketMode` | Byte |
| `com.xiaomi.burst.curReqIndex` | Integer |
| `com.xiaomi.burst.totalReqNum` | Integer |
| `com.xiaomi.camera.asd.FlashDuration` | Integer |
| `com.xiaomi.camera.asd.appFeatureEnableFlags` | Integer |
| `com.xiaomi.camera.asd.autoPixel` | Integer |
| `com.xiaomi.camera.asd.smartScene` | [B |
| `com.xiaomi.camera.autoCrop.autoCropEnable` | Boolean |
| `com.xiaomi.camera.autoCrop.autoCropState` | Integer |
| `com.xiaomi.camera.bokehConfig.request` | [B |
| `com.xiaomi.camera.captureSat.isFilterApplied` | Boolean |
| `com.xiaomi.camera.captureSat.isTimedContinuousCapture` | Boolean |
| `com.xiaomi.camera.colorLight.enabled` | Boolean |
| `com.xiaomi.camera.eiParams.loficEnable` | Integer |
| `com.xiaomi.camera.eiParams.manualAdjustEI` | Integer |
| `com.xiaomi.camera.fd.miFdBeautyData` | [B |
| `com.xiaomi.camera.flatSelfie.foldState` | Integer |
| `com.xiaomi.camera.longExposureControl` | Byte |
| `com.xiaomi.camera.longExposureMode` | Byte |
| `com.xiaomi.camera.masterLivePhoto.resetZoom` | Integer |
| `com.xiaomi.camera.preview.gpsLocation` | [D |
| `com.xiaomi.camera.preview.timezoneOffset` | Integer |
| `com.xiaomi.camera.rotationMatrix` | [F |
| `com.xiaomi.camera.streetCropRatio` | Float |
| `com.xiaomi.camera.stylizationType` | Byte |
| `com.xiaomi.camera.userZoomRatio.userZoomRatio` | Float |
| `com.xiaomi.camera.video.recordSwitch` | Integer |
| `com.xiaomi.camera.videoFilter.intensity` | Integer |
| `com.xiaomi.camera.watermark.enable` | Boolean |
| `com.xiaomi.capture.hint` | Byte |
| `com.xiaomi.cinematicIntellFocus.RegisterType` | Byte |
| `com.xiaomi.cinematicIntellFocus.TouchROI` | [I |
| `com.xiaomi.cinematicIntellTruck.Enable` | Boolean |
| `com.xiaomi.cinematicIntellTruck.TouchROI` | [I |
| `com.xiaomi.closeFocus.enable` | Integer |
| `com.xiaomi.depthExpand.mode` | Integer |
| `com.xiaomi.ext.control.liteGallery.status` | Integer |
| `com.xiaomi.ext.control.portraitFillLight.enabled` | Boolean |
| `com.xiaomi.faceAECstrategy.value` | Integer |
| `com.xiaomi.lens.aperture` | Float |
| `com.xiaomi.lens.apertureExposureMode` | Byte |
| `com.xiaomi.lens.apertureLock` | Byte |
| `com.xiaomi.lens.apertureMode` | Byte |
| `com.xiaomi.liveshot.enabled` | Integer |
| `com.xiaomi.miCam.exposureMetering.exposureMeteringMode` | Integer |
| `com.xiaomi.miCam.isoExpPriority.selectPriority` | Integer |
| `com.xiaomi.miCam.isoExpPriority.useIsoValue` | Integer |
| `com.xiaomi.miCam.streamConfigs.hdrVideoMode` | Byte |
| `com.xiaomi.mivi2.fgFrameNumber` | Integer |
| `com.xiaomi.mivi2.miui3rd` | Boolean |
| `com.xiaomi.mivi2.render` | [B |
| `com.xiaomi.mivi2.renderType` | Integer |
| `com.xiaomi.mivi2.sessionId` | Integer |
| `com.xiaomi.mivi2.supportDownCapture` | Byte |
| `com.xiaomi.mivi2.watermark` | [B |
| `com.xiaomi.mivi2.watermarkType` | Integer |
| `com.xiaomi.objectTrackFacsPoss.FacePoseEnable` | Boolean |
| `com.xiaomi.objectTrackingConfig.CancelTouchTrackAF` | Integer |
| `com.xiaomi.objectTrackingConfig.Enable` | Boolean |
| `com.xiaomi.objectTrackingConfig.RegisterROI` | graphics/Rect |
| `com.xiaomi.objectTrackingConfig.cropRegion` | graphics/Rect |
| `com.xiaomi.objectTrackingConfig.eyeEnable` | Boolean |
| `com.xiaomi.objectTrackingConfig.zoom` | Float |
| `com.xiaomi.panshotTruck.Enable` | Byte |
| `com.xiaomi.params.captureRatio` | Integer |
| `com.xiaomi.params.windowsFocus` | Boolean |
| `com.xiaomi.qcfa.expectSize` | util/Size |
| `com.xiaomi.saliency.origin.afRegions` | [hardware/camera2/params/MeteringRectangle |
| `com.xiaomi.satFastzoom.isZoomSlowDown` | Boolean |
| `com.xiaomi.satFastzoom.isZoomSpeedUp` | Boolean |
| `com.xiaomi.sessionparams.BokehMode` | Integer |
| `com.xiaomi.sessionparams.bokehRole` | Integer |
| `com.xiaomi.sessionparams.initAperture` | Float |
| `com.xiaomi.snapshot.isPureSnapshot` | Integer |
| `com.xiaomi.stableDiffusionSR.mode` | Integer |
| `com.xiaomi.streetshoot.enabled` | Boolean |
| `com.xiaomi.supermoon.enabled` | Boolean |
| `com.xiaomi.supernight.icon.mode` | Integer |
| `com.xiaomi.teleFallback.isDisable` | Boolean |
| `com.xiaomi.timelapse.value` | Integer |
| `com.xiaomi.videowatermark.orientation` | Integer |
| `org.quic.camera.recording.endOfStream` | Byte |
| `xiaomi.2mic.control.Audio2micStatus` | Integer |
| `xiaomi.FakeSat.enabled` | Integer |
| `xiaomi.HeicSnapshot.enabled` | Boolean |
| `xiaomi.MacroMode.enabled` | Boolean |
| `xiaomi.adjustSoftlightMode.brightness` | Integer |
| `xiaomi.adjustSoftlightMode.color` | Integer |
| `xiaomi.adjustSoftlightMode.enabled` | Boolean |
| `xiaomi.adjustSoftlightMode.lightmode` | Integer |
| `xiaomi.ai.asd.AiMoonEffectEnabled` | Boolean |
| `xiaomi.ai.asd.SnapshotReqInfo` | [B |
| `xiaomi.ai.asd.SunriseTime` | Long |
| `xiaomi.ai.asd.SunsetTime` | Long |
| `xiaomi.ai.asd.aiieEnable` | Boolean |
| `xiaomi.ai.asd.enabled` | Boolean |
| `xiaomi.ai.asd.isZSLHDR` | Integer |
| `xiaomi.ai.asd.period` | Integer |
| `xiaomi.ai.asd.sceneDetected` | Integer |
| `xiaomi.ai.asd.sceneDetectedExt` | Lta/s$a |
| `xiaomi.ai.asd.sdsrui` | Integer |
| `xiaomi.ai.asd.ultraHDgroupphotoEnable` | [B |
| `xiaomi.ai.misd.StateScene` | [Lta/q$a |
| `xiaomi.ai.misd.motionCaptureEnabledIcon` | Byte |
| `xiaomi.aiportraitdeblur.enabled` | Boolean |
| `xiaomi.ambilight.mode` | Integer |
| `xiaomi.app.presentation.display` | Boolean |
| `xiaomi.asd.enabled` | Boolean |
| `xiaomi.beauty.aiBeauty` | Boolean |
| `xiaomi.beauty.aiSceneDetected` | Integer |
| `xiaomi.beauty.ambientLightingType` | Integer |
| `xiaomi.beauty.beautyLevelApplied` | String |
| `xiaomi.beauty.beautyMode` | Integer |
| `xiaomi.beauty.beautyStyle` | Integer |
| `xiaomi.beauty.beautyStyleLevel` | Integer |
| `xiaomi.beauty.blushRatio` | Integer |
| `xiaomi.beauty.cheekBoneRatio` | Integer |
| `xiaomi.beauty.chinRatio` | Integer |
| `xiaomi.beauty.compareMode` | Integer |
| `xiaomi.beauty.enlargeEyeRatio` | Integer |
| `xiaomi.beauty.eyeBrowDyeRatio` | Integer |
| `xiaomi.beauty.filterAlphaRatio` | Integer |
| `xiaomi.beauty.hairPuffyRatio` | Integer |
| `xiaomi.beauty.hairlineRatio` | Integer |
| `xiaomi.beauty.headSlimRatio` | Integer |
| `xiaomi.beauty.jawRatio` | Integer |
| `xiaomi.beauty.lipGlossRatio` | Integer |
| `xiaomi.beauty.lipsRatio` | Integer |
| `xiaomi.beauty.makeupGender` | Integer |
| `xiaomi.beauty.neckRatio` | Integer |
| `xiaomi.beauty.noseRatio` | Integer |
| `xiaomi.beauty.noseTipRatio` | Integer |
| `xiaomi.beauty.portraitStarMode` | Integer |
| `xiaomi.beauty.pupilLineRatio` | Integer |
| `xiaomi.beauty.removeNevus` | Integer |
| `xiaomi.beauty.risoriusRatio` | Integer |
| `xiaomi.beauty.shoulderSlimRatio` | Integer |
| `xiaomi.beauty.skinColorRatio` | Integer |
| `xiaomi.beauty.skinColorType` | Integer |
| `xiaomi.beauty.skinSmoothRatio` | Integer |
| `xiaomi.beauty.slimFaceRatio` | Integer |
| `xiaomi.beauty.slimNoseRatio` | Integer |
| `xiaomi.beauty.smileRatio` | Integer |
| `xiaomi.beauty.stereoPerceptionRatio` | Integer |
| `xiaomi.beauty.teethWhitenRatio` | Integer |
| `xiaomi.beauty.templeRatio` | Integer |
| `xiaomi.beauty.whitenRatio` | Integer |
| `xiaomi.bokeh.fNumberApplied` | String |
| `xiaomi.bokeh.fallback` | Boolean |
| `xiaomi.bokeh.hdrEnabled` | Boolean |
| `xiaomi.bokeh.superNightEnabled` | Boolean |
| `xiaomi.burst.captureHint` | Integer |
| `xiaomi.burst.captureType` | Integer |
| `xiaomi.camera.awb.cct` | Integer |
| `xiaomi.capturefusion.isFusionOn` | Byte |
| `xiaomi.cinematicflare.flareApplied` | Integer |
| `xiaomi.colorRetention.enable` | Boolean |
| `xiaomi.colorRetention.frontEnable` | Boolean |
| `xiaomi.colorRetention.frontValue` | Integer |
| `xiaomi.colorRetention.value` | Integer |
| `xiaomi.colorenhancement.enabled` | Boolean |
| `xiaomi.correction.edgeEnable` | Byte |
| `xiaomi.depurple.enabled` | Byte |
| `xiaomi.device.orientation` | Integer |
| `xiaomi.distortion.distortioFpcData` | [B |
| `xiaomi.dyvideo.aeRegion` | [hardware/camera2/params/MeteringRectangle |
| `xiaomi.dyvideo.afRegion` | [hardware/camera2/params/MeteringRectangle |
| `xiaomi.faceGenderAndAge.enabled` | Boolean |
| `xiaomi.flash.mode` | Integer |
| `xiaomi.flip.enabled` | Boolean |
| `xiaomi.hdr.enabled` | Boolean |
| `xiaomi.hdr.hdrChecker.adrc` | Integer |
| `xiaomi.hdr.hdrChecker.enabled` | Boolean |
| `xiaomi.hdr.hdrChecker.sceneType` | Integer |
| `xiaomi.hdr.hdrChecker.status` | Integer |
| `xiaomi.hdr.hdrMode` | Integer |
| `xiaomi.hdr.raw.enabled` | Boolean |
| `xiaomi.hdr.sr.enabled` | Boolean |
| `xiaomi.hfrPreview.isHFRPreview` | Byte |
| `xiaomi.hht.enabled` | Boolean |
| `xiaomi.highqualityquickshot.isHQQuickshot` | Byte |
| `xiaomi.highqualityquickshot.needlimitMfnrNumFrames` | Byte |
| `xiaomi.imageQuality.forceDisableLLS` | Integer |
| `xiaomi.mfnr.anchorTimeStamp` | Long |
| `xiaomi.mfnr.enabled` | Boolean |
| `xiaomi.mfnr.frameNum` | Integer |
| `xiaomi.mimovie.enabled` | Boolean |
| `xiaomi.mivi.supernight.mode` | Integer |
| `xiaomi.motiondetection.area` | graphics/Rect |
| `xiaomi.motiondetection.enabled` | Integer |
| `xiaomi.movie.shot.mode` | Byte |
| `xiaomi.multiframe.inputNum` | Integer |
| `xiaomi.nightmotioncapture.mode` | Integer |
| `xiaomi.offlinelog.flush.enabled` | Byte |
| `xiaomi.panorama.p2s.enabled` | Boolean |
| `xiaomi.pro.video.histogram.stats.enabled` | Boolean |
| `xiaomi.protraitrepair.enabled` | Boolean |
| `xiaomi.quicksnapshot.isQuickSnapshot` | Boolean |
| `xiaomi.remosaic.enabled` | Boolean |
| `xiaomi.remosaic.enabledMode` | Integer |
| `xiaomi.sat.targetzoom` | Float |
| `xiaomi.satIsZooming.satIsZooming` | Byte |
| `xiaomi.shootingtime.timestamp` | Long |
| `xiaomi.smoothTransition.disablefallback` | Byte |
| `xiaomi.smoothTransition.enabled` | Boolean |
| `xiaomi.snapshot.backwardfetchframe.enabled` | Byte |
| `xiaomi.snapshot.exif.dateTime` | String |
| `xiaomi.snapshot.front.ScreenLighting.enabled` | Byte |
| `xiaomi.snapshot.front.ScreenLighting.level` | Integer |
| `xiaomi.snapshot.imageName` | String |
| `xiaomi.snapshot.isParallelSnapshot` | Boolean |
| `xiaomi.snapshotTorch.enabled` | Boolean |
| `xiaomi.softlightMode.enabled` | Byte |
| `xiaomi.specshot.mode.enabled` | Integer |
| `xiaomi.statistics.faceRectangles` | [graphics/Rect |
| `xiaomi.super.night.mode` | Integer |
| `xiaomi.super.night.target` | Integer |
| `xiaomi.superResolution.cropRegionMtk` | graphics/Rect |
| `xiaomi.superResolution.enabled` | Boolean |
| `xiaomi.superResolution.hdsrEvValueArray` | [I |
| `xiaomi.supernight.enabled` | Boolean |
| `xiaomi.supernight.mfnr.enabled` | Boolean |
| `xiaomi.supernight.raw.enabled` | Boolean |
| `xiaomi.swmf.enabled` | Boolean |
| `xiaomi.thermal.thermalLevel` | Integer |
| `xiaomi.video.recordControl` | Integer |
| `xiaomi.videoBokehParam.back` | Integer |
| `xiaomi.videoBokehParam.front` | Float |
| `xiaomi.videofilter.filterApplied` | Integer |
| `xiaomi.videofilter.filterCloudState` | Boolean |
| `xiaomi.watermark.debug` | Boolean |

</details>

<details><summary>Session (50)</summary>

| Nom | Type |
|---|---|
| `com.mediatek.camerapreviewcompression.CameraPreviewCompression` | Integer |
| `com.mediatek.configure.setting.initrequest` | [I |
| `com.mediatek.configure.setting.proprietaryRequest` | [I |
| `com.mediatek.control.capture.ispMetaEnable` | Byte |
| `com.mediatek.control.capture.raw10.convertfmt` | Integer |
| `com.mediatek.hdrfeature.hdrMode` | [I |
| `com.mediatek.multicamfeature.multiCamConfigScalerCropRegion` | [I |
| `com.mediatek.multicamfeature.multiCamFeatureMode` | Integer |
| `com.mediatek.smvrfeature.smvrMode` | [I |
| `com.mediatek.streamingfeature.hdr10` | Integer |
| `com.mediatek.streamingfeature.hfpsMode` | Integer |
| `com.mediatek.streamingfeature.pipDevices` | [I |
| `com.xiaomi.camera.bokehConfig.stream` | [B |
| `com.xiaomi.camera.dynamicFpsEnable` | Boolean |
| `com.xiaomi.camera.teleFallback.enable` | Byte |
| `com.xiaomi.camera.thirdPartyCalled` | Boolean |
| `com.xiaomi.cinematicIntellTruck.FeatureEnable` | Boolean |
| `com.xiaomi.control.qcfa.isSuperRemosaic` | Boolean |
| `com.xiaomi.miCam.sessionParameters.dynamicFpsConfig` | [F |
| `com.xiaomi.objectTrackingConfig.FeatureEnable` | Boolean |
| `com.xiaomi.panshotTruck.FeatureEnable` | Boolean |
| `com.xiaomi.sessionParams.enableVideoSuperEis` | Boolean |
| `com.xiaomi.sessionparams.EnableVideoHDR` | Integer |
| `com.xiaomi.sessionparams.asdDirtEnable` | Integer |
| `com.xiaomi.sessionparams.autoCropEnable` | Byte |
| `com.xiaomi.sessionparams.autoFraming` | Boolean |
| `com.xiaomi.sessionparams.bokehFallback` | Byte |
| `com.xiaomi.sessionparams.enableMasterLivePhoto` | Integer |
| `com.xiaomi.sessionparams.enableMasterLivePhoto.roleId` | Integer |
| `com.xiaomi.sessionparams.enableVideoWatermark` | Integer |
| `com.xiaomi.sessionparams.filterId` | Integer |
| `com.xiaomi.sessionparams.legendMode` | Byte |
| `com.xiaomi.sessionparams.livephoto.eis.enabled` | Boolean |
| `com.xiaomi.sessionparams.manualAe.config` | [J |
| `com.xiaomi.sessionparams.previewFullSize` | [I |
| `com.xiaomi.sessionparams.processId` | Integer |
| `com.xiaomi.sessionparams.snapToVideo` | Boolean |
| `com.xiaomi.sessionparams.stylizationType` | Byte |
| `com.xiaomi.sessionparams.videoMacro.enabled` | Boolean |
| `com.xiaomi.sessionparams.zoomratio` | Float |
| `org.codeaurora.qcamera3.sessionParameters.EnableInsensorZoom` | Integer |
| `org.codeaurora.qcamera3.sessionParameters.EnableMFHDR` | Integer |
| `org.codeaurora.qcamera3.sessionParameters.ExtendedMaxZoom` | Integer |
| `xiaomi.3mic.control.3micEnable` | Integer |
| `xiaomi.aishutter.enabled` | Byte |
| `xiaomi.hdr.performancemode.isHdrPerformanceMode` | Integer |
| `xiaomi.pro.video.log.enabled` | Boolean |
| `xiaomi.pro.video.movie.enabled` | Boolean |
| `xiaomi.video.cinelook.enabled` | Boolean |
| `xiaomi.videofilter.enabled` | Integer |

</details>

<details><summary>Caractéristiques (287)</summary>

| Nom | Type |
|---|---|
| `android.jpeg.maxSize` | Integer |
| `com.` | Byte |
| `com.` | [Integer |
| `com.mediatek.camerapreviewcompression.CameraPreviewCompressionModes` | [I |
| `com.mediatek.control.capture.early.notification.support` | [I |
| `com.mediatek.control.capture.ispMetaSizeForRaw` | [I |
| `com.mediatek.control.capture.ispMetaSizeForYuv` | [I |
| `com.mediatek.smvrfeature.availableSmvrModes` | [I |
| `com.mediatek.smvrfeature.availableSmvrV2Modes` | [I |
| `com.mediatek.streamingfeature.availableHfpsMaxResolutions` | [I |
| `com.xiaomi.HDRVideoDisplayMode.allLensDolbyConfig` | [I |
| `com.xiaomi.ai.misd.MiAlgoAsdVersion` | Float |
| `com.xiaomi.aishutter.misc` | Integer |
| `com.xiaomi.aishutter.supported` | Integer |
| `com.xiaomi.beauty.availableOptions` | String |
| `com.xiaomi.beauty.optionconfig.supported` | Integer |
| `com.xiaomi.camera.algoup.dualCalibrationData` | [B |
| `com.xiaomi.camera.autoCrop.autoCropSupportSize` | String |
| `com.xiaomi.camera.autoCrop.autoCropVersion` | Integer |
| `com.xiaomi.camera.bokehCaps.info` | [B |
| `com.xiaomi.camera.bokehinfo.bokehApertureAbilityMap` | [B |
| `com.xiaomi.camera.bokehinfo.bokehZoomRatio` | Float |
| `com.xiaomi.camera.bokehinfo.bokehZoomRatioMap` | [B |
| `com.xiaomi.camera.bokehinfo.isSupportSquareSize` | Integer |
| `com.xiaomi.camera.bokehinfo.multiZoomMask` | Integer |
| `com.xiaomi.camera.bokehinfo.reducepreviewsize` | [I |
| `com.xiaomi.camera.cinematicVideoSize` | [Integer |
| `com.xiaomi.camera.dualcal.info.dataInfo` | [B |
| `com.xiaomi.camera.dynamicFps.dynamicFps` | [F |
| `com.xiaomi.camera.expfeedback.thresholds` | [Float |
| `com.xiaomi.camera.livePhoto.videoSize` | [Integer |
| `com.xiaomi.camera.masterLivePhoto.enableBatch` | [I |
| `com.xiaomi.camera.masterLivePhoto.enableMiviEis` | [Integer |
| `com.xiaomi.camera.masterLivePhoto.info` | [I |
| `com.xiaomi.camera.masterLivePhoto.upscaleSize` | [Integer |
| `com.xiaomi.camera.preview.reduceSize` | [I |
| `com.xiaomi.camera.realSquare.supported` | Integer |
| `com.xiaomi.camera.satZoomSpeed.satZoomSpeed` | [B |
| `com.xiaomi.camera.satmap.supportSize` | [I |
| `com.xiaomi.camera.satmap.zoomRatioStarted` | Float |
| `com.xiaomi.camera.smoothTransition.enableOptZoomratio` | Boolean |
| `com.xiaomi.camera.smoothTransition.optUiZoomRange` | [F |
| `com.xiaomi.camera.smoothTransition.satZoomSlowDown` | [Integer |
| `com.xiaomi.camera.smoothTransition.satZoomSpeedUp` | [Integer |
| `com.xiaomi.camera.soundTimeWhenAnchor` | Integer |
| `com.xiaomi.camera.supportNewCinematic` | Boolean |
| `com.xiaomi.camera.supportedFeatures.cinematicQuality` | [Integer |
| `com.xiaomi.camera.supportedFeatures.doc.regionFocus` | Boolean |
| `com.xiaomi.camera.supportedFeatures.mivi.hsr` | [Integer |
| `com.xiaomi.camera.supportedFeatures.motionCapture.improveViaTrackFocus` | Byte |
| `com.xiaomi.camera.supportedFeatures.videoSuperEisQuality` | [Integer |
| `com.xiaomi.camera.supportedFeatures.videoWatermarkQuality` | [I |
| `com.xiaomi.camera.supportedfeatures.3rdLightWeightSupported` | Boolean |
| `com.xiaomi.camera.supportedfeatures.AIEnhancementVersion` | Byte |
| `com.xiaomi.camera.supportedfeatures.AIEnhancementVideoSupportVersion` | Byte |
| `com.xiaomi.camera.supportedfeatures.CamSupportedSlowMotion` | Integer |
| `com.xiaomi.camera.supportedfeatures.HighQualityQuickShotSupportMask` | Integer |
| `com.xiaomi.camera.supportedfeatures.MfnrSupernight` | Boolean |
| `com.xiaomi.camera.supportedfeatures.QuickShotDelayTimeFactor` | Integer |
| `com.xiaomi.camera.supportedfeatures.QuickShotNextCaptureMask` | Integer |
| `com.xiaomi.camera.supportedfeatures.RepeatingShootFormat` | Byte |
| `com.xiaomi.camera.supportedfeatures.RepeatingShootHdr` | Integer |
| `com.xiaomi.camera.supportedfeatures.TeleOisSupported` | Byte |
| `com.xiaomi.camera.supportedfeatures.UltraRawFeatureMask` | Integer |
| `com.xiaomi.camera.supportedfeatures.VideoHDRSupportFeature` | Integer |
| `com.xiaomi.camera.supportedfeatures.advanceVideoFilter` | Boolean |
| `com.xiaomi.camera.supportedfeatures.aiBeauty` | Boolean |
| `com.xiaomi.camera.supportedfeatures.aiportraitdeblur` | Byte |
| `com.xiaomi.camera.supportedfeatures.allScenesDolbySupport` | Integer |
| `com.xiaomi.camera.supportedfeatures.asd.aiComposition` | Boolean |
| `com.xiaomi.camera.supportedfeatures.attachPreview` | Integer |
| `com.xiaomi.camera.supportedfeatures.autoMoonSupported` | Byte |
| `com.xiaomi.camera.supportedfeatures.autoPixel` | Integer |
| `com.xiaomi.camera.supportedfeatures.beautyMakeup` | Boolean |
| `com.xiaomi.camera.supportedfeatures.beautyVersion` | Byte |
| `com.xiaomi.camera.supportedfeatures.bokehDepthBufferSize` | [I |
| `com.xiaomi.camera.supportedfeatures.bokehVendorID` | Integer |
| `com.xiaomi.camera.supportedfeatures.captureNoPreview` | Boolean |
| `com.xiaomi.camera.supportedfeatures.cinelook` | Boolean |
| `com.xiaomi.camera.supportedfeatures.cinematic` | Boolean |
| `com.xiaomi.camera.supportedfeatures.cloneStreamOptimization` | Boolean |
| `com.xiaomi.camera.supportedfeatures.colorBokehVersion` | Integer |
| `com.xiaomi.camera.supportedfeatures.colorenhancement` | Boolean |
| `com.xiaomi.camera.supportedfeatures.cshotrepeating` | Boolean |
| `com.xiaomi.camera.supportedfeatures.depthExpand` | Integer |
| `com.xiaomi.camera.supportedfeatures.dozipwithbss` | Boolean |
| `com.xiaomi.camera.supportedfeatures.dualVideo` | Boolean |
| `com.xiaomi.camera.supportedfeatures.edgeWideLDCSupported` | Boolean |
| `com.xiaomi.camera.supportedfeatures.enableLongPressSwitchVideo` | Boolean |
| `com.xiaomi.camera.supportedfeatures.exposuredelayfps` | [I |
| `com.xiaomi.camera.supportedfeatures.faceAnimationFront` | Boolean |
| `com.xiaomi.camera.supportedfeatures.fovCrop` | Boolean |
| `com.xiaomi.camera.supportedfeatures.fovcEnable` | Byte |
| `com.xiaomi.camera.supportedfeatures.groupPhoto` | Boolean |
| `com.xiaomi.camera.supportedfeatures.hdBeauty` | Boolean |
| `com.xiaomi.camera.supportedfeatures.hdhdr` | Integer |
| `com.xiaomi.camera.supportedfeatures.hdrMsnrType` | Byte |
| `com.xiaomi.camera.supportedfeatures.hdrSupported` | Boolean |
| `com.xiaomi.camera.supportedfeatures.insensorzoom` | Integer |
| `com.xiaomi.camera.supportedfeatures.isDualVideoPreviewBypassFlushReq` | Boolean |
| `com.xiaomi.camera.supportedfeatures.isEISNeedCloseCamera` | Integer |
| `com.xiaomi.camera.supportedfeatures.isMacroMutexWithHdr` | Byte |
| `com.xiaomi.camera.supportedfeatures.isNightVideoAppMoudleChange` | Boolean |
| `com.xiaomi.camera.supportedfeatures.isVideoHDRSupportSetFreq` | Integer |
| `com.xiaomi.camera.supportedfeatures.isVideoLogformatForEiSupported` | [Integer |
| `com.xiaomi.camera.supportedfeatures.isVideoNightNeedCloseCamera` | Integer |
| `com.xiaomi.camera.supportedfeatures.isVideoNightNeedCloseEV` | Integer |
| `com.xiaomi.camera.supportedfeatures.ispheifAvailable` | Integer |
| `com.xiaomi.camera.supportedfeatures.litecinematic` | Boolean |
| `com.xiaomi.camera.supportedfeatures.makeupGender` | Boolean |
| `com.xiaomi.camera.supportedfeatures.portraitFillLight` | Boolean |
| `com.xiaomi.camera.supportedfeatures.portraitStarMode` | Boolean |
| `com.xiaomi.camera.supportedfeatures.portraitStarModeVersion` | Integer |
| `com.xiaomi.camera.supportedfeatures.proSatSupported` | Boolean |
| `com.xiaomi.camera.supportedfeatures.quickshotSensitivity` | [Integer |
| `com.xiaomi.camera.supportedfeatures.remosaicyuvlpnr` | Boolean |
| `com.xiaomi.camera.supportedfeatures.removeNevus` | Boolean |
| `com.xiaomi.camera.supportedfeatures.satPip` | Byte |
| `com.xiaomi.camera.supportedfeatures.smartSceneCardForceLofic` | [Integer |
| `com.xiaomi.camera.supportedfeatures.smartSceneFeature` | Integer |
| `com.xiaomi.camera.supportedfeatures.smartSceneThreshold` | [Integer |
| `com.xiaomi.camera.supportedfeatures.specshot` | Boolean |
| `com.xiaomi.camera.supportedfeatures.stableDiffusionSR` | Integer |
| `com.xiaomi.camera.supportedfeatures.streetFeatureMask` | Integer |
| `com.xiaomi.camera.supportedfeatures.superVideoFilterVersion` | Integer |
| `com.xiaomi.camera.supportedfeatures.supportVideoLofic` | Integer |
| `com.xiaomi.camera.supportedfeatures.supportVideoLoficQuality` | [Integer |
| `com.xiaomi.camera.supportedfeatures.supportVideoLogLofic` | Integer |
| `com.xiaomi.camera.supportedfeatures.supportedAlgoEngineHdr` | Integer |
| `com.xiaomi.camera.supportedfeatures.supportedBokehHdr` | Integer |
| `com.xiaomi.camera.supportedfeatures.timelapsevideofps` | [I |
| `com.xiaomi.camera.supportedfeatures.ultraPixelCaptureDuration` | [I |
| `com.xiaomi.camera.supportedfeatures.ultraRawSupported` | Boolean |
| `com.xiaomi.camera.supportedfeatures.videoBeauty` | Boolean |
| `com.xiaomi.camera.supportedfeatures.videoBokeh` | Boolean |
| `com.xiaomi.camera.supportedfeatures.videoBokeh.sizeInfo` | [Integer |
| `com.xiaomi.camera.supportedfeatures.videoBokehFront` | Boolean |
| `com.xiaomi.camera.supportedfeatures.videoColorRetentionBack` | Boolean |
| `com.xiaomi.camera.supportedfeatures.videoColorRetentionFront` | Boolean |
| `com.xiaomi.camera.supportedfeatures.videoHdrSupported` | Boolean |
| `com.xiaomi.camera.supportedfeatures.videoOpenGate` | Boolean |
| `com.xiaomi.camera.supportedfeatures.videobeautyeis` | Boolean |
| `com.xiaomi.camera.supportedfeatures.videobeautyscreenshot` | Integer |
| `com.xiaomi.camera.supportedfeatures.videofilter` | Boolean |
| `com.xiaomi.camera.supportedfeatures.videologBitformat` | Integer |
| `com.xiaomi.camera.supportedfeatures.videologformat` | Byte |
| `com.xiaomi.camera.supportedfeatures.videologformatForEncodec` | Boolean |
| `com.xiaomi.camera.supportedfeatures.videomimovie` | Boolean |
| `com.xiaomi.camera.supportedfeatures.zoomRatios.focalLength35mm` | [F |
| `com.xiaomi.camera.videoMode.unSupportVideoSnapshot` | Integer |
| `com.xiaomi.camera.videomultisat.enable` | Byte |
| `com.xiaomi.camera.videomultisat.videoSatQualities` | [Integer |
| `com.xiaomi.camera.videosat.secondScreenZoomRange` | [F |
| `com.xiaomi.camera.videosat.supportedHdr10plus` | Integer |
| `com.xiaomi.camera.videosat.zoomRange` | [F |
| `com.xiaomi.cameraid.role.cameraIds` | [I |
| `com.xiaomi.capabilities.Cinelook.quality` | [Integer |
| `com.xiaomi.capabilities.MIVISuperNightSupportMask` | Integer |
| `com.xiaomi.capabilities.MasterFilter.quality` | [Integer |
| `com.xiaomi.capabilities.addScanIn3ALockStatus` | Integer |
| `com.xiaomi.capabilities.backSingleBokehSupported` | Integer |
| `com.xiaomi.capabilities.closeFocusSupported` | [Float |
| `com.xiaomi.capabilities.idcg.quality` | [Integer |
| `com.xiaomi.capabilities.isPhyicalMultiCameraSupported` | Boolean |
| `com.xiaomi.capabilities.isZoomRatioSupported` | Boolean |
| `com.xiaomi.capabilities.isp_version` | Byte |
| `com.xiaomi.capabilities.mfnr_bokeh_supported` | Byte |
| `com.xiaomi.capabilities.quick_view_mask` | Integer |
| `com.xiaomi.capabilities.quick_view_support` | Boolean |
| `com.xiaomi.capabilities.replaceSessionSupported` | Boolean |
| `com.xiaomi.capabilities.videoBokeh.supportedQuality` | [Integer |
| `com.xiaomi.capabilities.videoDuration.unlimitedMask` | Integer |
| `com.xiaomi.capabilities.videoHdr.quality` | [Integer |
| `com.xiaomi.capabilities.videoNight.quality` | [Integer |
| `com.xiaomi.capabilities.videoStabilization.OnDemandStream` | Boolean |
| `com.xiaomi.capabilities.videoStabilization.VHdrSupported` | Byte |
| `com.xiaomi.capabilities.videoStabilization.endOfStreamType` | Integer |
| `com.xiaomi.capabilities.videoStabilization.previewSupported` | Byte |
| `com.xiaomi.capabilities.videologformat.quality` | [Integer |
| `com.xiaomi.capturefusion.auxsensorId` | Integer |
| `com.xiaomi.ciqlutconfig.mask` | Integer |
| `com.xiaomi.ciqsupport.supported` | Byte |
| `com.xiaomi.delayRecordAfControl.value` | Integer |
| `com.xiaomi.device.capabilities.3AFeaturesMask` | Integer |
| `com.xiaomi.dng.postprocsupported` | Byte |
| `com.xiaomi.docMode.macroDisable` | Integer |
| `com.xiaomi.ext.capabilities.enableUfsForm` | Byte |
| `com.xiaomi.ext.capabilities.filter.version` | Float |
| `com.xiaomi.ext.capabilities.livePhoto.version` | Integer |
| `com.xiaomi.ext.capabilities.livephoto.eisCropFactor` | Float |
| `com.xiaomi.ext.capabilities.livephoto.maxSizeTable` | [F |
| `com.xiaomi.ext.capabilities.support.quickviewPlus` | Integer |
| `com.xiaomi.ext.capabilities.support.smallPicCheck` | Byte |
| `com.xiaomi.ext.capabilities.watermark.version` | Float |
| `com.xiaomi.fakesat.FakeSatJpegSize` | [util/Size |
| `com.xiaomi.fakesat.FakeSatYuvSize` | [util/Size |
| `com.xiaomi.fakesat.FakeSatYuvSizeV2` | [B |
| `com.xiaomi.flash.info.bitDisable` | Byte |
| `com.xiaomi.flash.screenLight.brightness` | Integer |
| `com.xiaomi.gpu.enableGPURotation` | Integer |
| `com.xiaomi.legendMode.capsInfo` | [B |
| `com.xiaomi.lens.info.availableApertureExposureModes` | [B |
| `com.xiaomi.lens.info.availableApertures` | [F |
| `com.xiaomi.lens.info.lowResAvailableApertures` | [F |
| `com.xiaomi.mfnr.algoup` | Integer |
| `com.xiaomi.miCam.capabilities.videoZoom.maxDigitalZoom` | [Integer |
| `com.xiaomi.mivi.supportStreaming` | Boolean |
| `com.xiaomi.mtkCam.videoSat.supportedHdr10plus` | Integer |
| `com.xiaomi.precaptureaf.supported` | Integer |
| `com.xiaomi.qcfa.customSizes` | [I |
| `com.xiaomi.qcfa.supported` | Byte |
| `com.xiaomi.scaler.availableCaptureMaxZoomRatio` | Float |
| `com.xiaomi.scaler.availableLimitStreamConfigurations` | [hardware/camera2/params/StreamConfiguration |
| `com.xiaomi.scaler.availableManualRawStreamConfigurations` | [hardware/camera2/params/StreamConfiguration |
| `com.xiaomi.scaler.availableMinDigitalZoom` | Float |
| `com.xiaomi.scaler.availableSlowMotionMaxZoomRatio` | Float |
| `com.xiaomi.scaler.availableSuperResolutionStreamConfigurations` | [hardware/camera2/params/StreamConfiguration |
| `com.xiaomi.scaler.realAvailableMinDigitalZoom` | Float |
| `com.xiaomi.sensor.info.binningFactor` | Integer |
| `com.xiaomi.sensor.info.depthOfField` | [F |
| `com.xiaomi.sensor.info.focalLength35mm` | Float |
| `com.xiaomi.sensorDepurple.disable` | Byte |
| `com.xiaomi.sensorInfo.fullsizeQuad.isoRange` | [I |
| `com.xiaomi.smartFOV.zoomRatioMap` | [F |
| `com.xiaomi.snapshot.qvstream_need_mask` | Integer |
| `com.xiaomi.stats_struct_size.ADRCOffsetInAECFrameControl` | Integer |
| `com.xiaomi.stats_struct_size.AECExposureDataSize` | Integer |
| `com.xiaomi.streamingfeature.availablehFrontMaxResolutions` | [Integer |
| `com.xiaomi.supernight.se.zoomRatio` | [F |
| `com.xiaomi.teleFallback.isSupported` | Boolean |
| `com.xiaomi.videosat.supportedRange` | Integer |
| `org.codeaurora.qcamera3.additional_hfr_video_sizes.hfr_video_size` | [I |
| `org.codeaurora.qcamera3.additional_hfr_video_sizes.valid_number` | Integer |
| `org.codeaurora.qcamera3.platformCapabilities.ExtendedMaxZoom` | Float |
| `org.codeaurora.qcamera3.quadra_cfa.activeArraySize` | graphics/Rect |
| `org.codeaurora.qcamera3.quadra_cfa.availableStreamConfigurations` | [hardware/camera2/params/StreamConfiguration |
| `org.codeaurora.qcamera3.sessionParameters.enableStatsVisualizer` | Byte |
| `org.codeaurora.qcamera3.sharpness.range` | [I |
| `org.codeaurora.qcamera3.sharpness.strength` | Integer |
| `org.quic.camera2.customhfrfps.info.NumberOfStructureParameters` | Integer |
| `xiaomi.adjustSoftlight.colorawb.value` | [Integer |
| `xiaomi.adjustSoftlightMode.setting.support` | [I |
| `xiaomi.camera.bokehinfo.MDEvList` | [I |
| `xiaomi.camera.bokehinfo.masterCameraId` | Integer |
| `xiaomi.camera.bokehinfo.masterCameraId1X` | Integer |
| `xiaomi.camera.bokehinfo.masterOptimalRawSize1X` | [I |
| `xiaomi.camera.bokehinfo.masterOptimalSize` | [I |
| `xiaomi.camera.bokehinfo.masterOptimalSize1X` | [I |
| `xiaomi.camera.bokehinfo.optimalPictureSize` | [I |
| `xiaomi.camera.bokehinfo.slaveCameraId` | Integer |
| `xiaomi.camera.bokehinfo.slaveCameraId1X` | Integer |
| `xiaomi.camera.bokehinfo.slaveOptimalRawSize` | [I |
| `xiaomi.camera.bokehinfo.slaveOptimalRawSize1X` | [I |
| `xiaomi.camera.bokehinfo.slaveOptimalSize` | [I |
| `xiaomi.capabilities.bokehBeautyLensSupported` | Byte |
| `xiaomi.capabilities.bokehFallbackSupported` | Byte |
| `xiaomi.capabilities.bokehMDmodeSupported` | Byte |
| `xiaomi.capabilities.idcgSupported` | Integer |
| `xiaomi.capabilities.isNightYuvReprocSupported` | Byte |
| `xiaomi.capabilities.macro_zoom_feature` | Byte |
| `xiaomi.capabilities.stylizationTypeMask` | Integer |
| `xiaomi.capabilities.videoMiTrackAF.quality` | [Integer |
| `xiaomi.capabilities.videoStabilization.DolbyHDREISSupported` | Boolean |
| `xiaomi.capabilities.videoStabilization.isLivePhotoEISSupported` | Byte |
| `xiaomi.capabilities.videoStabilization.isZoomEISPipSupported` | Byte |
| `xiaomi.fovcrop.operationModes` | [I |
| `xiaomi.hdr.disableRTStream` | Integer |
| `xiaomi.hdr.supportedFlashHdr` | Boolean |
| `xiaomi.imageQuality.available` | Integer |
| `xiaomi.jpeg.capbilities.availableThumbnailSizes` | [I |
| `xiaomi.scaler.availableHeicStreamConfigurations` | [hardware/camera2/params/StreamConfiguration |
| `xiaomi.sensor.info.activeArraySize` | graphics/Rect |
| `xiaomi.sensor.info.exposureTimeRange` | [J |
| `xiaomi.sensor.info.sensitivityRange` | [I |
| `xiaomi.smoothTransition.enableSatZoomingButton` | Boolean |
| `xiaomi.smoothTransition.nearRangeMode` | Boolean |
| `xiaomi.smoothTransition.xiaomiSatMaxZoom` | Float |
| `xiaomi.superResolution.InputCropInfo` | [B |
| `xiaomi.superResolution.disableRTStream` | Integer |
| `xiaomi.superResolution.isHdsrZSLSupported` | Integer |
| `xiaomi.superResolution.isZSLSupported` | Integer |
| `xiaomi.superResolution.zoomRatioThresholdQuickshotByMfnr` | [B |
| `xiaomi.superResolution.zoomRatioThresholdToStartSr` | [B |
| `xiaomi.supernight.capture.processRaw.enable` | Integer |
| `xiaomi.videohdrmode.value` | Integer |
| `xiaomi.videosize.CustomSizes` | [Integer |
| `xiaomi.yuv.format` | Integer |

</details>

<details><summary>Résultats (178)</summary>

| Nom | Type |
|---|---|
| `com.addParameters.sprdNotifyNextCapture` | Integer |
| `com.mediatek.3afeature.aishutCapture` | [I |
| `com.mediatek.3afeature.aishutExposuretime` | Integer |
| `com.mediatek.3afeature.aishutISO` | Integer |
| `com.mediatek.control.capture.next.ready` | [I |
| `com.mediatek.control.capture.preCollectEnable` | [I |
| `com.mi.node.miaihighlight.isFrameShake` | Integer |
| `com.qualcomm.qti.fdResult.gender` | [B |
| `com.qualcomm.qti.fdResult.pet` | [B |
| `com.xiaomi.ZOOMEisStatus.isZoomEisLocked` | Boolean |
| `com.xiaomi.afinfo.afScreenDebugInfo` | [B |
| `com.xiaomi.ai.tuning.detectedScene` | Integer |
| `com.xiaomi.camera.asd.autoMoonTrigger` | Integer |
| `com.xiaomi.camera.asd.dirtResult` | [B |
| `com.xiaomi.camera.asd.groupPhoto` | [B |
| `com.xiaomi.camera.asd.smartFeatureSuggest` | Integer |
| `com.xiaomi.camera.autoCrop.autoCropData` | [F |
| `com.xiaomi.camera.bokehConfig.result` | [B |
| `com.xiaomi.camera.eiParams.currentEIValue` | Integer |
| `com.xiaomi.camera.fd.headInfo` | [I |
| `com.xiaomi.camera.longExposureControl` | Byte |
| `com.xiaomi.camera.mivi.shotDelay` | Integer |
| `com.xiaomi.camera.quicksnapshot.isDsacQuickSnapshot` | [B |
| `com.xiaomi.camera.videoDebugInfo.videoinfoForEachFrame` | [B |
| `com.xiaomi.capturefusion.isPipelineReady` | Byte |
| `com.xiaomi.depthExpand.mode` | Integer |
| `com.xiaomi.dummyluxmeter.value` | Integer |
| `com.xiaomi.ext.control.algo.load.type` | Integer |
| `com.xiaomi.facefeatures.LeftEye` | graphics/Rect |
| `com.xiaomi.facefeatures.RightEye` | graphics/Rect |
| `com.xiaomi.hdr.raw.hdrChecker` | [B |
| `com.xiaomi.lens.apertureDarkSceneFlag` | Byte |
| `com.xiaomi.lens.apertureExposureMode` | Byte |
| `com.xiaomi.lens.apertureLock` | Byte |
| `com.xiaomi.liveshot.enable3SSE` | Integer |
| `com.xiaomi.maxexp.timeout.ms` | Integer |
| `com.xiaomi.mfnr.anchorTimeStamp` | Long |
| `com.xiaomi.miCam.dfx.aeScreenDisplay` | [B |
| `com.xiaomi.miCam.dfx.afScreenDisplay` | [B |
| `com.xiaomi.miCam.video.ainrStatus` | Integer |
| `com.xiaomi.mivi2.exif` | String |
| `com.xiaomi.mivi2.luxIndex` | Float |
| `com.xiaomi.mivi2.outputSize` | util/Size |
| `com.xiaomi.multiframe.keyframeId` | Integer |
| `com.xiaomi.objectTrackFacsPoss.FacePose` | [I |
| `com.xiaomi.portraitrelux.status` | [B |
| `com.xiaomi.sensor.info.focalLength35mm` | Float |
| `com.xiaomi.sessionparams.stylizationType` | Integer |
| `com.xiaomi.stableDiffusionSR.mode` | Integer |
| `com.xiaomi.statsaec.AECISOValue` | Integer |
| `com.xiaomi.streetshoot.afDelay` | Integer |
| `com.xiaomi.subjectTracker.roiResultApp` | [B |
| `com.xiaomi.sysState.memPressureLevel` | Integer |
| `org.quic.camera2.statsconfigs.AECIsInsensorHDR` | Byte |
| `xiaomi.3Adebug.SFEParameter` | [B |
| `xiaomi.Ellc.mode` | Integer |
| `xiaomi.FakeSat.enabled` | Integer |
| `xiaomi.HeicSnapshot.enabled` | Boolean |
| `xiaomi.ai.asd.DepthExtend` | [B |
| `xiaomi.ai.asd.SDSRTrigger` | Integer |
| `xiaomi.ai.asd.ScreenInfo` | [B |
| `xiaomi.ai.asd.SmartAE` | [B |
| `xiaomi.ai.asd.SnapshotReqInfo` | [B |
| `xiaomi.ai.asd.asdExifInfo` | String |
| `xiaomi.ai.asd.isHDRHighThermal` | Integer |
| `xiaomi.ai.asd.isZSLHDR` | Integer |
| `xiaomi.ai.asd.sceneDetected` | Integer |
| `xiaomi.ai.asd.sceneDetectedAEResult` | [B |
| `xiaomi.ai.asd.sceneDetectedAFResult` | [B |
| `xiaomi.ai.asd.sdsrui` | Integer |
| `xiaomi.ai.cameraAgent.screenInfo` | [B |
| `xiaomi.ai.misd.CaptureExpTime` | [B |
| `xiaomi.ai.misd.NonSemanticScene` | [B |
| `xiaomi.ai.misd.SemanticScene` | [B |
| `xiaomi.ai.misd.StateScene` | [B |
| `xiaomi.ai.misd.SuperNightCaptureExpTime` | [B |
| `xiaomi.ai.misd.SuperNightExif` | [B |
| `xiaomi.ai.misd.bandingSceneType` | Integer |
| `xiaomi.ai.misd.hdrmotionDetected` | Byte |
| `xiaomi.ai.misd.isSingleHDR` | Integer |
| `xiaomi.ai.misd.laserDist` | [B |
| `xiaomi.ai.misd.miaitof` | Byte |
| `xiaomi.ai.misd.motionCaptureFlicker` | Integer |
| `xiaomi.ai.misd.motionCaptureFrameType` | Integer |
| `xiaomi.ai.misd.motionCaptureGain` | Float |
| `xiaomi.ai.misd.motionCaptureOrigExp` | Integer |
| `xiaomi.ai.misd.motionCaptureType` | Integer |
| `xiaomi.ai.misd.motionCaptureType1` | Integer |
| `xiaomi.ai.misd.motionVelocity` | [B |
| `xiaomi.battery.CapacityRemindMask` | Integer |
| `xiaomi.battery.emergency.Level` | Integer |
| `xiaomi.beauty.aiSceneDetected` | Integer |
| `xiaomi.beauty.beautyLevelApplied` | String |
| `xiaomi.beauty.bodySlimRatio` | Integer |
| `xiaomi.beauty.buttPlumpSlimRatio` | Integer |
| `xiaomi.beauty.chinRatio` | Integer |
| `xiaomi.beauty.enlargeEyeRatio` | Integer |
| `xiaomi.beauty.hairlineRatio` | Integer |
| `xiaomi.beauty.headSlimRatio` | Integer |
| `xiaomi.beauty.legSlimRatio` | Integer |
| `xiaomi.beauty.lipsRatio` | Integer |
| `xiaomi.beauty.noseRatio` | Integer |
| `xiaomi.beauty.oneKeySlimRatio` | Integer |
| `xiaomi.beauty.risoriusRatio` | Integer |
| `xiaomi.beauty.shoulderSlimRatio` | Integer |
| `xiaomi.beauty.skinColorRatio` | Integer |
| `xiaomi.beauty.skinSmoothRatio` | Integer |
| `xiaomi.beauty.slimFaceRatio` | Integer |
| `xiaomi.beauty.slimNoseRatio` | Integer |
| `xiaomi.beauty.smileRatio` | Integer |
| `xiaomi.bokeh.enabled` | Boolean |
| `xiaomi.bokeh.hdrEnabled` | Boolean |
| `xiaomi.bokeh.triggerFallback` | Byte |
| `xiaomi.bokehrear.enabled` | Boolean |
| `xiaomi.camera.af.type` | Integer |
| `xiaomi.camera.awb.colorTemperature` | [B |
| `xiaomi.capturefusion.imageType` | Byte |
| `xiaomi.debugInfo.info` | [B |
| `xiaomi.depurple.enabled` | Byte |
| `xiaomi.distortion.distortioFpcData` | [B |
| `xiaomi.distortion.ultraWideDistortionLevel` | Byte |
| `xiaomi.exifInfo.info` | [B |
| `xiaomi.exifInfo.videoinfo` | [B |
| `xiaomi.faceAnalyzeResult.age` | [F |
| `xiaomi.faceAnalyzeResult.gender` | [F |
| `xiaomi.faceAnalyzeResult.prop` | [F |
| `xiaomi.faceAnalyzeResult.score` | [F |
| `xiaomi.fd.mifdcaptureparam` | [B |
| `xiaomi.hdr.hdrChecker` | [B |
| `xiaomi.hdr.hdrChecker.adrc` | Integer |
| `xiaomi.hdr.hdrChecker.sceneType` | Integer |
| `xiaomi.hdr.hdrDetected` | Byte |
| `xiaomi.hdr.hdrFrameReq` | [I |
| `xiaomi.hdr.hdrMode` | Integer |
| `xiaomi.hdr.srhdrDetected` | Byte |
| `xiaomi.hdr.srhdrRequestNumber` | [B |
| `xiaomi.hht.disabled` | Boolean |
| `xiaomi.histogram.stats` | [I |
| `xiaomi.mfnr.enabled` | Boolean |
| `xiaomi.mivi.algo.disable` | Integer |
| `xiaomi.mivi.supernight.mode` | Integer |
| `xiaomi.performance.dump.enabled` | Integer |
| `xiaomi.qvga.light.number` | Integer |
| `xiaomi.remosaic.detectedMode` | Integer |
| `xiaomi.sat.aceSceneResult.FaceConfidenceTag` | [B |
| `xiaomi.sat.aceSceneResult.FaceLumaTag` | [B |
| `xiaomi.sat.afSceneResult.afDistanceInfo` | [B |
| `xiaomi.sat.dbg.satDbgInfo` | [B |
| `xiaomi.sat.rawsize` | util/Size |
| `xiaomi.sat.real.bv` | Integer |
| `xiaomi.shootingtime.timestamp` | Long |
| `xiaomi.smoothTransition.detected` | Boolean |
| `xiaomi.smoothTransition.fallbackRole` | Byte |
| `xiaomi.smoothTransition.isNearRangeScene` | Byte |
| `xiaomi.smoothTransition.isSatMapDisplay` | Boolean |
| `xiaomi.smoothTransition.mapInnerRect` | [B |
| `xiaomi.smoothTransition.mapROI` | [B |
| `xiaomi.smoothTransition.masterCameraId` | Integer |
| `xiaomi.smoothTransition.physicalCameraId` | Integer |
| `xiaomi.snapshot.XDREnable` | Integer |
| `xiaomi.snapshot.adrc` | Integer |
| `xiaomi.snapshot.imageName` | String |
| `xiaomi.snapshot.shotType` | Integer |
| `xiaomi.specshot.mode.detected` | Integer |
| `xiaomi.specshot.mode.enabled` | Integer |
| `xiaomi.statistics.faceRectangles` | [graphics/Rect |
| `xiaomi.super.night.exposure` | Long |
| `xiaomi.superResolution.cropRegionMtk` | graphics/Rect |
| `xiaomi.supernight.aeplinechecker` | [I |
| `xiaomi.supernight.checker` | [B |
| `xiaomi.supernight.enabled` | Boolean |
| `xiaomi.swmf.disabled` | Boolean |
| `xiaomi.swmf.enabled` | Boolean |
| `xiaomi.thermal.AlgoDisableMask` | Integer |
| `xiaomi.thermal.IsOnTripod` | Integer |
| `xiaomi.thermal.controlBrightness` | Integer |
| `xiaomi.thermal.thermalLevel` | Integer |
| `xiaomi.thermal.thermalResult` | Integer |

</details>
