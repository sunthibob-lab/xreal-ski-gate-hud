using System.Collections.Generic;
using SkiGates.Core;
using UnityEngine;
using UnityEngine.XR;
#if SKIGATES_XREAL_SDK
using Unity.XR.XREAL;
#endif

namespace SkiGates
{
    /// <summary>
    /// Minimal optical see-through test for XREAL Air 2 + Beam Pro (Unity + XREAL SDK build).
    ///
    /// The scene holds two 3D slalom poles (red and blue, real size) floating in front of you
    /// and a small self-check text. Nothing else: no camera feed, no video, no skybox, no backdrop.
    /// The camera clears to black. On the Air 2's optical see-through display black adds no light,
    /// so the real world stays visible; this follows XREAL's own "XR Interaction Setup" prefab
    /// (Camera: Solid Color, RGB 0,0,0).
    ///
    /// Tracking: the Air 2 gives 3DoF (rotation only). The poles stay put when you turn your head,
    /// but they are NOT anchored to anything real: walking moves them with you.
    /// This is a stationary display test. Do not wear it while skiing.
    /// </summary>
    public sealed class SeeThroughTestApp : MonoBehaviour
    {
        [Tooltip("The camera XR renders (the setup menu creates it). Defaults to Camera.main.")]
        public Camera xrCamera;
        public Material redMaterial;
        public Material blueMaterial;

        readonly SkiInput _input = new SkiInput();
        readonly List<XRDisplaySubsystem> _displays = new List<XRDisplaySubsystem>();
        readonly HashSet<Renderer> _own = new HashSet<Renderer>();
        HeadPoseDriver _head;
        Transform _anchor, _red, _blue;
        TextMesh _text;
        int _distanceIndex = SeeThroughTest.DefaultDistanceIndex;
        SeeThroughTest.Visible _visible = SeeThroughTest.Visible.Both;
        float _nextReport;
        bool _logged;

        void Start()
        {
            Application.targetFrameRate = 60;
            if (xrCamera == null) xrCamera = Camera.main;
            ConfigureTransparentCamera(xrCamera);
            _head = xrCamera.GetComponent<HeadPoseDriver>();

            _anchor = new GameObject("Test Anchor").transform;
            var mesh = BuildPoleMesh();
            _red = CreatePole("Red pole", mesh, redMaterial);
            _blue = CreatePole("Blue pole", mesh, blueMaterial);
            _text = CreateText();
            Recenter();
            Layout();
        }

        /// <summary>Black, fully transparent clear; no skybox. Black = transparent on the Air 2.</summary>
        public static void ConfigureTransparentCamera(Camera cam)
        {
            cam.clearFlags = CameraClearFlags.SolidColor;
            cam.backgroundColor = new Color(0, 0, 0, 0);
            cam.allowHDR = false;
            cam.nearClipPlane = 0.1f;
            cam.farClipPlane = 100f;
            RenderSettings.skybox = null;
            RenderSettings.fog = false;
        }

        static Mesh BuildPoleMesh()
        {
            SeeThroughTest.Cylinder(24, SeeThroughTest.PoleDiameterM / 2, SeeThroughTest.PoleHeightM,
                out var p, out var n, out var t);
            var v = new Vector3[p.Length / 3]; var nv = new Vector3[v.Length];
            for (int i = 0; i < v.Length; i++)
            {
                v[i] = new Vector3(p[3 * i], p[3 * i + 1], p[3 * i + 2]);
                nv[i] = new Vector3(n[3 * i], n[3 * i + 1], n[3 * i + 2]);
            }
            var mesh = new Mesh { name = "Slalom pole 27 mm x 1.8 m", vertices = v, normals = nv, triangles = t };
            mesh.RecalculateBounds();
            return mesh;
        }

        Transform CreatePole(string name, Mesh mesh, Material material)
        {
            var go = new GameObject(name);
            go.transform.SetParent(_anchor, false);
            go.AddComponent<MeshFilter>().sharedMesh = mesh;
            var mr = go.AddComponent<MeshRenderer>();
            mr.sharedMaterial = material;
            mr.shadowCastingMode = UnityEngine.Rendering.ShadowCastingMode.Off;
            mr.receiveShadows = false;
            _own.Add(mr);
            return go.transform;
        }

        TextMesh CreateText()
        {
            var go = new GameObject("Self-check text");
            go.transform.SetParent(_anchor, false);
            var tm = go.AddComponent<TextMesh>();
#if UNITY_2022_2_OR_NEWER
            var font = Resources.GetBuiltinResource<Font>("LegacyRuntime.ttf");
#else
            var font = Resources.GetBuiltinResource<Font>("Arial.ttf");
#endif
            tm.font = font;
            tm.fontSize = 48;
            tm.anchor = TextAnchor.UpperCenter;
            tm.alignment = TextAlignment.Left;
            tm.color = new Color(0.85f, 0.85f, 0.85f);
            var mr = go.GetComponent<MeshRenderer>();
            if (font != null) mr.sharedMaterial = font.material;
            _own.Add(mr);
            return tm;
        }

        /// <summary>Poles centred at eye height, side by side, at the chosen distance straight ahead.</summary>
        void Layout()
        {
            float d = (float)SeeThroughTest.DistancesM[_distanceIndex];
            float half = (float)SeeThroughTest.PoleGapM / 2;
            float bottom = -(float)SeeThroughTest.PoleHeightM / 2; // relative to eye height
            _red.localPosition = new Vector3(-half, bottom, d);
            _blue.localPosition = new Vector3(half, bottom, d);
            _red.gameObject.SetActive(_visible == SeeThroughTest.Visible.Both || _visible == SeeThroughTest.Visible.RedOnly);
            _blue.gameObject.SetActive(_visible == SeeThroughTest.Visible.Both || _visible == SeeThroughTest.Visible.BlueOnly);
            // Text: 2.5 m away, below the line of sight, small (≈ 1.4 cm letters ≈ 0.3°).
            _text.transform.localPosition = new Vector3(0, -0.32f, 2.5f);
            _text.characterSize = 0.014f * 10f / _text.fontSize;
        }

        /// <summary>Put the test straight ahead of where you are looking (yaw only), at eye level.</summary>
        void Recenter()
        {
            float yaw = _head != null ? _head.CurrentYaw : xrCamera.transform.eulerAngles.y;
            _anchor.SetPositionAndRotation(xrCamera.transform.position, Quaternion.Euler(0, yaw, 0));
        }

        void Update()
        {
            var cmd = _input.Poll();
            if ((cmd & SkiCommand.StartPause) != 0) _text.gameObject.SetActive(!_text.gameObject.activeSelf);
            if ((cmd & SkiCommand.SpeedUp) != 0) _distanceIndex = Mathf.Min(_distanceIndex + 1, SeeThroughTest.DistancesM.Length - 1);
            if ((cmd & SkiCommand.SpeedDown) != 0) _distanceIndex = Mathf.Max(_distanceIndex - 1, 0);
            if ((cmd & SkiCommand.NextCourse) != 0) _visible = SeeThroughTest.Next(_visible);
            if ((cmd & (SkiCommand.Reset | SkiCommand.Recenter)) != 0) Recenter();
            if (cmd != SkiCommand.None) { Layout(); _nextReport = 0; }

            if (Time.unscaledTime >= _nextReport)
            {
                _nextReport = Time.unscaledTime + 0.5f;
                var r = Read();
                var checks = SeeThroughTest.Evaluate(r);
                _text.text = SeeThroughTest.Report(r, checks);
                if (!_logged && Time.unscaledTime > 3f)
                {
                    // adb logcat -s Unity | grep SEE-THROUGH
                    Debug.Log("[SkiGates] " + _text.text.Replace('\n', '|'));
                    _logged = true;
                }
            }
        }

        SeeThroughTest.Readings Read()
        {
            var r = new SeeThroughTest.Readings
            {
                XrDevice = XRSettings.loadedDeviceName,
                XrDeviceActive = XRSettings.isDeviceActive,
                CameraStereo = xrCamera.stereoEnabled,
                StereoMode = XRSettings.enabled ? XRSettings.stereoRenderingMode.ToString() : "",
                HeadTracking = _head != null && _head.IsTracking,
                ClearIsSolidColor = xrCamera.clearFlags == CameraClearFlags.SolidColor,
                ClearR = xrCamera.backgroundColor.r, ClearG = xrCamera.backgroundColor.g,
                ClearB = xrCamera.backgroundColor.b, ClearA = xrCamera.backgroundColor.a,
                SkyboxSet = RenderSettings.skybox != null && xrCamera.clearFlags == CameraClearFlags.Skybox,
                DistanceM = SeeThroughTest.DistancesM[_distanceIndex],
                Visible = _visible,
            };
#if SKIGATES_XREAL_SDK
            // Ask the glasses what they can do (XREAL SDK 3.1.0, XREALPlugin).
            r.Glasses = XREALPlugin.GetDeviceType().ToString();
            r.TrackingMode = XREALPlugin.GetTrackingType().ToString();
            r.PositionTracking = XREALPlugin.IsHMDFeatureSupported(XREALSupportedFeature.XREAL_FEATURE_PERCEPTION_HEAD_TRACKING_POSITION);
            r.GlassesCamera = XREALPlugin.IsHMDFeatureSupported(XREALSupportedFeature.XREAL_FEATURE_RGB_CAMERA);
#endif
            SubsystemManager.GetSubsystems(_displays);
            foreach (var d in _displays)
            {
                if (!d.running) continue;
                r.DisplayRunning = true;
                r.ProviderSaysOpaque = d.displayOpaque;
                r.RenderPasses = d.GetRenderPassCount();
                break;
            }
            if (xrCamera.stereoEnabled)
            {
                // Eye positions from the view matrices the XR provider hands the camera.
                Vector3 l = xrCamera.GetStereoViewMatrix(Camera.StereoscopicEye.Left).inverse.GetColumn(3);
                Vector3 rr = xrCamera.GetStereoViewMatrix(Camera.StereoscopicEye.Right).inverse.GetColumn(3);
                r.EyeSeparationM = Vector3.Distance(l, rr);
            }
            foreach (var rend in FindObjectsOfType<Renderer>())
            {
                // Only what this camera draws (the Beam Pro's virtual-controller UI is another camera).
                if (_own.Contains(rend) || !rend.enabled || !rend.gameObject.activeInHierarchy) continue;
                if ((xrCamera.cullingMask & (1 << rend.gameObject.layer)) == 0) continue;
                r.UnexpectedRenderers++;
                if (r.UnexpectedNames.Count < 4) r.UnexpectedNames.Add(rend.name);
            }
            return r;
        }
    }
}
