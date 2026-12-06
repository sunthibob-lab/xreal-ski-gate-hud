using System;
using System.IO;
using SkiGates.Core;
using UnityEngine;

namespace SkiGates
{
    /// <summary>
    /// Stationary geo-course viewer for XREAL Air 2 + Beam Pro.
    ///
    /// What is real: the course comes from GPS coordinates (exported from the
    /// Android app as GPX), the viewer's position comes from the host's location
    /// service when it has one, and head ROTATION comes from the Air 2 (3DoF via
    /// <see cref="HeadPoseDriver"/>). What is NOT available on this hardware: head
    /// position (6DoF) and spatial anchors, so the course is aligned to north
    /// once, using the Beam Pro compass, and is not pinned to the real slope.
    /// The course is hidden while GPS shows the user moving.
    /// </summary>
    public sealed class GeoViewerApp : MonoBehaviour
    {
        public Camera xrCamera;
        public Material gateMaterial;
        [Tooltip("Course file name in Application.persistentDataPath (copy the GPX exported by the Android app there).")]
        public string courseFile = "course.gpx";

        GeoCourse _course;
        LocalProjection _proj;
        GeoCourseView _view;
        Transform _aligned;
        TextMesh _status, _notice;
        readonly SkiInput _input = new SkiInput();
        readonly MovementDetector _movement = new MovementDetector();
        bool _usingGps;
        double _lastLocationTimestamp;
        bool _locationOk;

        /// <summary>
        /// UnityEngine.Input (location, compass) throws when Player Settings >
        /// Active Input Handling is "Input System Package (New)" only. Use "Both".
        /// </summary>
        bool TryInput(Action a)
        {
            try { a(); return true; }
            catch (InvalidOperationException e) { Debug.LogWarning("[SkiGates] Location/compass unavailable: " + e.Message); return false; }
        }

        void Start()
        {
            if (xrCamera == null) xrCamera = Camera.main;
            xrCamera.clearFlags = CameraClearFlags.SolidColor;
            xrCamera.backgroundColor = Color.black; // transparent on the glasses
            xrCamera.farClipPlane = 600f;
            BuildHud();

            _aligned = new GameObject("North-aligned course").transform;
            _aligned.position = new Vector3(xrCamera.transform.position.x, 0, xrCamera.transform.position.z);
            _view = new GameObject("Geo course").AddComponent<GeoCourseView>();
            _view.baseMaterial = gateMaterial;
            _view.transform.SetParent(_aligned, false);

            if (!LoadCourse()) return;
            // Unity LocationService / Compass (UnityEngine.Input). Needs the location permission;
            // on a device without GNSS this fails or stays coarse and the viewer uses the course start.
            _locationOk = TryInput(() => { Input.location.Start(5f, 1f); Input.compass.enabled = true; });
            PlaceViewer(null);
            _notice.text = "STATIONARY VIEWER · NOT FOR USE WHILE SKIING\nHold the Beam Pro pointing where you look, then tap to align north.";
        }

        bool LoadCourse()
        {
            string path = Path.Combine(Application.persistentDataPath, courseFile);
            try
            {
                string xml = File.Exists(path) ? File.ReadAllText(path) : (Resources.Load<TextAsset>("course")?.text);
                if (xml == null) { _notice.text = "No course found.\nCopy a GPX exported by the Android app to:\n" + path; return false; }
                _course = GeoCourse.ParseGpx(xml);
                _proj = new LocalProjection(_course.Gates[0].Point);
                return true;
            }
            catch (Exception e)
            {
                _notice.text = "Could not read course: " + e.Message;
                return false;
            }
        }

        /// <summary>Viewer at the GPS position if usable and near the course, else 20 m uphill of gate 1.</summary>
        void PlaceViewer(LocationInfo? fix)
        {
            double e, n;
            if (fix.HasValue && fix.Value.horizontalAccuracy <= MovementDetector.UsableAccuracyM &&
                Geo.DistanceM(new GeoPoint(fix.Value.latitude, fix.Value.longitude), _proj.Origin) < 3000)
            {
                _proj.ToLocal(new GeoPoint(fix.Value.latitude, fix.Value.longitude), out e, out n);
                _usingGps = true;
            }
            else
            {
                double d = _course.DirectionDeg(0) * Math.PI / 180;
                e = -20 * Math.Sin(d); n = -20 * Math.Cos(d);
                _usingGps = false;
            }
            _view.Build(_course, _proj, e, n);
        }

        void Update()
        {
            if (_course == null) return;
            var cmd = _input.Poll();
            if ((cmd & (SkiCommand.StartPause | SkiCommand.Recenter)) != 0) AlignNorth();

            if (_locationOk && Input.location.status == LocationServiceStatus.Running)
            {
                var d = Input.location.lastData;
                if (d.timestamp > _lastLocationTimestamp)
                {
                    _lastLocationTimestamp = d.timestamp;
                    _movement.Add(new GeoPoint(d.latitude, d.longitude), d.horizontalAccuracy, d.timestamp);
                    if (!_usingGps) PlaceViewer(d);
                }
            }
            bool moving = _movement.Moving;
            _view.gameObject.SetActive(!moving);
            _status.text = (moving ? "COURSE HIDDEN WHILE MOVING · STOP TO VIEW\n" : "") +
                           _course.Name + " · " + _course.Gates.Count + " gates · " +
                           (_usingGps ? "viewer at your GPS position (±" + Input.location.lastData.horizontalAccuracy.ToString("0") + " m)"
                               : _locationOk ? "viewer above gate 1 (no usable GPS)" : "viewer above gate 1 (location unavailable: set Active Input Handling to Both)") +
                           "\nHead tracking: 3DoF rotation (Air 2). No 6DoF, no spatial anchors. Positions ±several m.";
        }

        /// <summary>
        /// Course rotation R = headYaw - compassHeading: a course bearing B then
        /// appears at head yaw R + B. Assumes the Beam Pro points where the user looks.
        /// </summary>
        void AlignNorth()
        {
            float headYaw = xrCamera.transform.eulerAngles.y;
            float heading = 0f;
            if (_locationOk) TryInput(() => heading = Input.compass.trueHeading);
            _aligned.rotation = Quaternion.Euler(0, headYaw - heading, 0);
            _notice.text = "";
        }

        void BuildHud()
        {
#if UNITY_2022_2_OR_NEWER
            var font = Resources.GetBuiltinResource<Font>("LegacyRuntime.ttf");
#else
            var font = Resources.GetBuiltinResource<Font>("Arial.ttf");
#endif
            TextMesh Make(string name, float y, float h, Color c)
            {
                var go = new GameObject(name);
                go.transform.SetParent(xrCamera.transform, false);
                go.transform.localPosition = new Vector3(0, y, 2.5f);
                var tm = go.AddComponent<TextMesh>();
                tm.font = font; tm.fontSize = 64; tm.characterSize = h * 10f / 64; tm.anchor = TextAnchor.MiddleCenter;
                tm.alignment = TextAlignment.Center; tm.color = c;
                go.GetComponent<MeshRenderer>().sharedMaterial = font.material;
                return tm;
            }
            _status = Make("Geo status", -0.42f, 0.028f, new Color(0.6f, 0.65f, 0.67f));
            _notice = Make("Geo notice", 0f, 0.045f, SkiGateStyle.Warn);
        }
    }
}
