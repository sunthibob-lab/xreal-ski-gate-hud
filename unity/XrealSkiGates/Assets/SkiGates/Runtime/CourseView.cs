using System.Collections.Generic;
using SkiGates.Core;
using UnityEngine;

namespace SkiGates
{
    /// <summary>
    /// Builds gate objects for a course and moves them towards the viewer as the
    /// run progresses. The viewer stays at the origin (3DoF), the course moves.
    /// </summary>
    public sealed class CourseView : MonoBehaviour
    {
        [Tooltip("Unlit material whose colour is tinted per object. Built-in 'Unlit/Color' works well.")]
        public Material baseMaterial;

        readonly List<GateObject> _gates = new List<GateObject>();
        readonly List<Transform> _snowMarks = new List<Transform>();
        GateObject _finish;
        Transform _targetBar;
        Course _course;
        MaterialPropertyBlock _mpb;
        static readonly int ColorId = Shader.PropertyToID("_Color");

        const float SnowSpacing = 6f;
        const int SnowMarkPairs = 16;

        sealed class GateObject
        {
            public Transform Root;
            public Renderer[] Renderers;
            public Color[] Colors;
        }

        public void Build(Course course)
        {
            Clear();
            _course = course;
            _mpb ??= new MaterialPropertyBlock();
            foreach (var g in course.Gates)
            {
                var c = g.Color == GateColor.Red ? SkiGateStyle.Red : SkiGateStyle.Blue;
                _gates.Add(CreateGate("Gate " + (g.Index + 1), (float)g.WidthM, SkiGateStyle.PoleHeight,
                    SkiGateStyle.PanelHeight, c, c));
            }
            _finish = CreateGate("Finish", (float)course.Finish.WidthM, 3.2f, 0.7f, SkiGateStyle.White, SkiGateStyle.FinishBanner);
            _targetBar = CreateBox("Next gate marker", transform, Vector3.zero, Vector3.one, SkiGateStyle.White).transform;
            for (int i = 0; i < SnowMarkPairs * 2; i++)
                _snowMarks.Add(CreateBox("Snow mark", transform, Vector3.zero, new Vector3(0.12f, 0.04f, 1.6f), SkiGateStyle.SnowMark).transform);
        }

        public void Clear()
        {
            for (int i = transform.childCount - 1; i >= 0; i--) Destroy(transform.GetChild(i).gameObject);
            _gates.Clear(); _snowMarks.Clear(); _finish = null; _targetBar = null;
        }

        /// <summary>Place everything relative to the skier at <paramref name="distanceM"/> on the course.</summary>
        public void Render(RunSession run, float animTime)
        {
            if (_course == null) return;
            double d = run.DistanceM;
            float lateral = (float)run.LateralM;
            float pulse = 0.85f + 0.15f * Mathf.Sin(animTime * 2f * Mathf.PI * 1.2f);

            for (int i = 0; i < _gates.Count; i++)
            {
                var g = _course.Gates[i];
                double rel = g.DistanceM - d;
                bool visible = rel > -3 && rel < SkiGateStyle.ViewAheadM;
                var go = _gates[i];
                go.Root.gameObject.SetActive(visible);
                if (!visible) continue;
                go.Root.localPosition = new Vector3((float)g.CenterX - lateral, -SkiGateStyle.EyeHeight, (float)rel);
                bool isNext = run.HasNextGate && run.NextGate.Index == g.Index;
                SetIntensity(go, isNext ? pulse : 0.82f, (float)rel);
            }

            double fr = _course.Finish.DistanceM - d;
            bool finishVisible = fr > -3 && fr < SkiGateStyle.ViewAheadM;
            _finish.Root.gameObject.SetActive(finishVisible);
            if (finishVisible)
            {
                _finish.Root.localPosition = new Vector3((float)_course.Finish.CenterX - lateral, -SkiGateStyle.EyeHeight, (float)fr);
                SetIntensity(_finish, 0.95f, (float)fr);
            }

            _targetBar.gameObject.SetActive(run.HasNextGate);
            if (run.HasNextGate)
            {
                var n = run.NextGate;
                _targetBar.localPosition = new Vector3((float)n.CenterX - lateral,
                    SkiGateStyle.PoleHeight + 0.12f - SkiGateStyle.EyeHeight, (float)(n.DistanceM - d));
                _targetBar.localScale = new Vector3((float)n.WidthM + 0.3f, 0.1f, 0.1f);
            }

            // Snow markers either side of the line, recycled as the skier moves.
            double first = System.Math.Floor(d / SnowSpacing) * SnowSpacing;
            for (int k = 0; k < SnowMarkPairs; k++)
            {
                double m = first + (k + 1) * SnowSpacing;
                float x = (float)_course.LateralAt(m) - lateral;
                float z = (float)(m - d);
                _snowMarks[k * 2].localPosition = new Vector3(x - 7f, 0.02f - SkiGateStyle.EyeHeight, z);
                _snowMarks[k * 2 + 1].localPosition = new Vector3(x + 7f, 0.02f - SkiGateStyle.EyeHeight, z);
            }
        }

        void SetIntensity(GateObject go, float intensity, float distance)
        {
            // Fade to black (= transparent on the glasses) in the distance.
            float t = Mathf.Clamp01((distance - SkiGateStyle.FogStart) / (SkiGateStyle.FogEnd - SkiGateStyle.FogStart));
            float fog = 1f - t * t * (3f - 2f * t);
            for (int i = 0; i < go.Renderers.Length; i++)
            {
                var c = go.Colors[i] * (intensity * fog);
                c.a = 1f;
                go.Renderers[i].GetPropertyBlock(_mpb);
                _mpb.SetColor(ColorId, c);
                go.Renderers[i].SetPropertyBlock(_mpb);
            }
        }

        GateObject CreateGate(string name, float width, float poleHeight, float panelHeight, Color poleColor, Color panelColor)
        {
            var root = new GameObject(name).transform;
            root.SetParent(transform, false);
            float half = width / 2f, t = SkiGateStyle.PoleThickness;
            var left = CreateBox("Pole L", root, new Vector3(-half, poleHeight / 2f, 0), new Vector3(t, poleHeight, t), poleColor);
            var right = CreateBox("Pole R", root, new Vector3(half, poleHeight / 2f, 0), new Vector3(t, poleHeight, t), poleColor);
            var panel = CreateBox("Panel", root, new Vector3(0, poleHeight - panelHeight / 2f - 0.05f, 0),
                new Vector3(width - t, panelHeight, 0.04f), panelColor);
            return new GateObject
            {
                Root = root,
                Renderers = new[] { left.GetComponent<Renderer>(), right.GetComponent<Renderer>(), panel.GetComponent<Renderer>() },
                Colors = new[] { poleColor, poleColor, panelColor * 0.9f },
            };
        }

        GameObject CreateBox(string name, Transform parent, Vector3 pos, Vector3 size, Color color)
        {
            var box = GameObject.CreatePrimitive(PrimitiveType.Cube);
            box.name = name;
            Destroy(box.GetComponent<Collider>());
            box.transform.SetParent(parent, false);
            box.transform.localPosition = pos;
            box.transform.localScale = size;
            var r = box.GetComponent<Renderer>();
            if (baseMaterial != null) r.sharedMaterial = baseMaterial;
            r.shadowCastingMode = UnityEngine.Rendering.ShadowCastingMode.Off;
            r.receiveShadows = false;
            _mpb ??= new MaterialPropertyBlock();
            _mpb.SetColor(ColorId, color);
            r.SetPropertyBlock(_mpb);
            return box;
        }
    }
}
