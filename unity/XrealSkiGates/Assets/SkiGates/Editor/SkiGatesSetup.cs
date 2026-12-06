using System;
using System.IO;
using System.Linq;
using UnityEditor;
using UnityEditor.SceneManagement;
using UnityEngine;
using UnityEngine.Rendering;

namespace SkiGates.EditorTools
{
    /// <summary>
    /// One-click project configuration, scene creation and APK build.
    /// Player settings follow the "Manual Configuration" table in the XREAL SDK
    /// "Getting Started" guide. Enabling the XREAL loader in XR Plug-in Management
    /// is done by hand (Project Validation > Fix All), as XREAL recommends.
    /// </summary>
    public static class SkiGatesSetup
    {
        const string Root = "Assets/SkiGates";
        const string ScenePath = Root + "/Scenes/SkiGates.unity";
        const string MaterialPath = Root + "/Materials/GateUnlit.mat";
        const string ApkPath = "Builds/XrealSkiGates.apk";

        [MenuItem("Ski Gates/1. Configure Android Player Settings")]
        public static void ConfigurePlayer()
        {
            if (EditorUserBuildSettings.activeBuildTarget != BuildTarget.Android)
                EditorUserBuildSettings.SwitchActiveBuildTarget(BuildTargetGroup.Android, BuildTarget.Android);

            // BuildTargetGroup overloads exist in every supported Unity version (2021.3+);
            // newer versions may suggest NamedBuildTarget instead (warning only).
            const BuildTargetGroup android = BuildTargetGroup.Android;
            PlayerSettings.companyName = "SkiGateHud";
            PlayerSettings.productName = "XREAL Ski Gates";
            PlayerSettings.SetApplicationIdentifier(android, "com.skigatehud.xreal");
            PlayerSettings.defaultInterfaceOrientation = UIOrientation.Portrait;
            PlayerSettings.SetUseDefaultGraphicsAPIs(BuildTarget.Android, false);
            PlayerSettings.SetGraphicsAPIs(BuildTarget.Android, new[] { GraphicsDeviceType.OpenGLES3 });
            PlayerSettings.SetScriptingBackend(android, ScriptingImplementation.IL2CPP);
            PlayerSettings.Android.targetArchitectures = AndroidArchitecture.ARM64;
            PlayerSettings.Android.minSdkVersion = AndroidSdkVersions.AndroidApiLevel29;
            PlayerSettings.Android.targetSdkVersion = AndroidSdkVersions.AndroidApiLevelAuto;
            PlayerSettings.Android.forceSDCardPermission = true; // "Write Permission: External(SDCard)"
            QualitySettings.vSyncCount = 0;
            Debug.Log("[SkiGates] Android player settings configured. Next: enable XREAL in " +
                      "Project Settings > XR Plug-in Management > Android, then run Project Validation > Fix All.");
        }

        [MenuItem("Ski Gates/2. Create Ski Gates Scene")]
        public static void CreateScene()
        {
            Directory.CreateDirectory(Root + "/Scenes");
            Directory.CreateDirectory(Root + "/Materials");

            var material = AssetDatabase.LoadAssetAtPath<Material>(MaterialPath);
            if (material == null)
            {
                var shader = Shader.Find("Unlit/Color");
                if (shader == null) throw new InvalidOperationException("Built-in shader 'Unlit/Color' not found.");
                material = new Material(shader) { name = "GateUnlit", enableInstancing = true };
                AssetDatabase.CreateAsset(material, MaterialPath);
            }

            var scene = EditorSceneManager.NewScene(NewSceneSetup.EmptyScene, NewSceneMode.Single);
            RenderSettings.ambientMode = AmbientMode.Flat;
            RenderSettings.ambientLight = Color.black;
            RenderSettings.skybox = null;

            var camGo = new GameObject("Main Camera") { tag = "MainCamera" };
            var cam = camGo.AddComponent<Camera>();
            cam.clearFlags = CameraClearFlags.SolidColor;
            cam.backgroundColor = Color.black;
            cam.nearClipPlane = 0.1f;
            cam.farClipPlane = 200f;
            camGo.AddComponent<HeadPoseDriver>();
            camGo.transform.position = new Vector3(0, SkiGateStyle.EyeHeight, 0);

            var app = new GameObject("Ski Gates App").AddComponent<SkiGatesApp>();
            app.xrCamera = cam;
            app.gateMaterial = material;

            EditorSceneManager.SaveScene(scene, ScenePath);
            EditorBuildSettings.scenes = new[] { new EditorBuildSettingsScene(ScenePath, true) };
            AssetDatabase.SaveAssets();
            Debug.Log("[SkiGates] Scene created at " + ScenePath + " and added to Build Settings.");
        }

        const string GeoScenePath = Root + "/Scenes/GeoCourseViewer.unity";

        /// <summary>V2: stationary viewer for a GPS course exported from the Android app (GPX).</summary>
        [MenuItem("Ski Gates/2b. Create Geo Course Viewer Scene (V2)")]
        public static void CreateGeoScene()
        {
            CreateScene(); // ensures folders and the material exist
            var material = AssetDatabase.LoadAssetAtPath<Material>(MaterialPath);
            var scene = EditorSceneManager.NewScene(NewSceneSetup.EmptyScene, NewSceneMode.Single);
            RenderSettings.ambientMode = AmbientMode.Flat;
            RenderSettings.ambientLight = Color.black;
            RenderSettings.skybox = null;
            var camGo = new GameObject("Main Camera") { tag = "MainCamera" };
            var cam = camGo.AddComponent<Camera>();
            camGo.AddComponent<HeadPoseDriver>();
            camGo.transform.position = new Vector3(0, 1.7f, 0);
            var app = new GameObject("Geo Viewer App").AddComponent<GeoViewerApp>();
            app.xrCamera = cam;
            app.gateMaterial = material;
            EditorSceneManager.SaveScene(scene, GeoScenePath);
            EditorBuildSettings.scenes = new[] { new EditorBuildSettingsScene(GeoScenePath, true), new EditorBuildSettingsScene(ScenePath, true) };
            AssetDatabase.SaveAssets();
            Debug.Log("[SkiGates] Geo viewer scene created at " + GeoScenePath + " (first in Build Settings). " +
                      "Copy course.gpx to Application.persistentDataPath on the device.");
        }

        [MenuItem("Ski Gates/3. Build APK")]
        public static void BuildApk()
        {
            if (!File.Exists(ScenePath)) CreateScene();
            Directory.CreateDirectory(Path.GetDirectoryName(ApkPath));
            var options = new BuildPlayerOptions
            {
                scenes = EditorBuildSettings.scenes.Where(s => s.enabled).Select(s => s.path).ToArray(),
                locationPathName = ApkPath,
                target = BuildTarget.Android,
                options = BuildOptions.None,
            };
            var report = BuildPipeline.BuildPlayer(options);
            Debug.Log("[SkiGates] Build " + report.summary.result + ": " + Path.GetFullPath(ApkPath));
            if (Application.isBatchMode && report.summary.result != UnityEditor.Build.Reporting.BuildResult.Succeeded)
                EditorApplication.Exit(1);
        }

        /// <summary>For command-line builds: Unity.exe -batchmode -quit -projectPath ... -executeMethod SkiGates.EditorTools.SkiGatesSetup.BatchBuild</summary>
        public static void BatchBuild()
        {
            ConfigurePlayer();
            CreateScene();
            BuildApk();
        }
    }
}
