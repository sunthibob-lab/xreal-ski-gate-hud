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
            cam.backgroundColor = new Color(0, 0, 0, 0); // black, alpha 0 (as SeeThroughTestApp)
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

        const string TestScenePath = Root + "/Scenes/SeeThroughTest.unity";

        /// <summary>
        /// Step 0 (do this first on new hardware): two floating real-size poles on a black,
        /// see-through background, plus on-glasses self-checks. Becomes the first scene in the build.
        /// See docs/SEE_THROUGH_TEST.md.
        /// </summary>
        [MenuItem("Ski Gates/0. Create See-Through Test Scene (start here)")]
        public static void CreateSeeThroughTestScene()
        {
            Directory.CreateDirectory(Root + "/Scenes");
            Directory.CreateDirectory(Root + "/Materials");
            var red = PoleMaterial("PoleRed", SkiGateStyle.Red);
            var blue = PoleMaterial("PoleBlue", SkiGateStyle.Blue);

            var scene = EditorSceneManager.NewScene(NewSceneSetup.EmptyScene, NewSceneMode.Single);
            RenderSettings.skybox = null;
            RenderSettings.fog = false;
            // Some ambient so the shaded side of a pole is dim, not black (black = invisible).
            RenderSettings.ambientMode = AmbientMode.Flat;
            RenderSettings.ambientLight = new Color(0.28f, 0.28f, 0.28f);

            var lightGo = new GameObject("Key light");
            var light = lightGo.AddComponent<Light>();
            light.type = LightType.Directional;
            light.intensity = 1.0f;
            light.shadows = LightShadows.None;
            lightGo.transform.rotation = Quaternion.Euler(35f, -40f, 0f);

            var camGo = new GameObject("Main Camera") { tag = "MainCamera" };
            var cam = camGo.AddComponent<Camera>();
            SeeThroughTestApp.ConfigureTransparentCamera(cam);
            camGo.AddComponent<HeadPoseDriver>();
            camGo.transform.position = new Vector3(0, SkiGateStyle.EyeHeight, 0);

            var app = new GameObject("See-Through Test").AddComponent<SeeThroughTestApp>();
            app.xrCamera = cam;
            app.redMaterial = red;
            app.blueMaterial = blue;

            EditorSceneManager.SaveScene(scene, TestScenePath);
            var list = new System.Collections.Generic.List<EditorBuildSettingsScene> { new EditorBuildSettingsScene(TestScenePath, true) };
            foreach (var s in EditorBuildSettings.scenes)
                if (s.path != TestScenePath) list.Add(s);
            EditorBuildSettings.scenes = list.ToArray();
            AssetDatabase.SaveAssets();
            Debug.Log("[SkiGates] See-through test scene created at " + TestScenePath +
                      " and placed first in Build Settings. Build with 'Ski Gates/3. Build APK'.");
        }

        static Material PoleMaterial(string name, Color color)
        {
            string path = Root + "/Materials/" + name + ".mat";
            var m = AssetDatabase.LoadAssetAtPath<Material>(path);
            if (m != null) return m;
            // Built-in Standard shader: lit (looks round) and supports single-pass instanced stereo.
            var shader = Shader.Find("Standard");
            if (shader == null) throw new InvalidOperationException("Built-in shader 'Standard' not found.");
            m = new Material(shader) { name = name, enableInstancing = true, color = color };
            m.SetFloat("_Glossiness", 0.35f);
            AssetDatabase.CreateAsset(m, path);
            return m;
        }

        /// <summary>Command line: -executeMethod SkiGates.EditorTools.SkiGatesSetup.BatchBuildSeeThroughTest</summary>
        public static void BatchBuildSeeThroughTest()
        {
            ConfigurePlayer();
            CreateSeeThroughTestScene();
            BuildApk();
        }

        [MenuItem("Ski Gates/3. Build APK")]
        public static void BuildApk()
        {
            if (EditorBuildSettings.scenes.Length == 0) CreateScene();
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
