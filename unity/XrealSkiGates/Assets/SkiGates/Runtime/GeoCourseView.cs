using System.Collections.Generic;
using SkiGates.Core;
using UnityEngine;

namespace SkiGates
{
    /// <summary>
    /// Places a <see cref="GeoCourse"/> in world space: +X = east, +Z = north,
    /// 1 unit = 1 m, origin = the viewer's feet (ground). Rotate this transform about Y
    /// to align north with the head-tracking frame (see <see cref="GeoViewerApp"/>).
    /// Heights: each gate stands at (its GPX &lt;ele&gt; − the viewer's ground altitude)
    /// when the file carries altitudes (lidar ground heights from the Android app);
    /// otherwise at y = 0 (flat). The viewer's ground altitude is an estimate.
    /// Gates are giant-slalom style like the Android renderer: per side two poles
    /// 0.75 m apart with a panel between them, outer poles WidthM apart.
    /// </summary>
    public sealed class GeoCourseView : MonoBehaviour
    {
        public Material baseMaterial;
        static readonly int ColorId = Shader.PropertyToID("_Color");
        MaterialPropertyBlock _mpb;
        readonly List<GameObject> _objects = new List<GameObject>();

        public const float PanelM = 0.75f, PanelH = 0.5f;
        /// <summary>True when the last Build used per-gate altitudes (else the course was drawn flat).</summary>
        public bool UsedElevation { get; private set; }

        public void Build(GeoCourse course, LocalProjection proj, double viewerEast, double viewerNorth)
        {
            double groundAlt = course.EstimateGroundAlt(proj, viewerEast, viewerNorth);
            UsedElevation = !double.IsNaN(groundAlt);
            Clear();
            _mpb ??= new MaterialPropertyBlock();
            for (int i = 0; i < course.Gates.Count; i++)
            {
                var g = course.Gates[i];
                proj.ToLocal(g.Point, out double e, out double n);
                var root = new GameObject("Gate " + (i + 1)).transform;
                root.SetParent(transform, false);
                float y = UsedElevation && g.Point.HasAlt ? (float)(g.Point.Alt - groundAlt) : 0f;
                root.localPosition = new Vector3((float)(e - viewerEast), y, (float)(n - viewerNorth));
                // Unity yaw is clockwise from +Z (north) seen from above, like a compass bearing.
                root.localRotation = Quaternion.Euler(0, (float)course.DirectionDeg(i), 0);
                var c = g.Color == GateColor.Red ? SkiGateStyle.Red : SkiGateStyle.Blue;
                // On the additive display dimmer = more see-through: surveyed gates full strength,
                // map estimates dimmer, planned gates faint. None of them is anchored to the real pole.
                if (g.Source == GateSource.MapEstimate) c *= 0.6f;
                else if (g.Source == GateSource.Planned) c *= 0.35f;
                float half = (float)g.WidthM / 2, t = SkiGateStyle.PoleThickness, ph = SkiGateStyle.PoleHeight;
                float pw = Mathf.Min(PanelM, half * 0.45f);
                foreach (float side in new[] { -1f, 1f })
                {
                    float outer = side * half, inner = side * (half - pw);
                    Box(root, new Vector3(outer, ph / 2, 0), new Vector3(t, ph, t), c);
                    Box(root, new Vector3(inner, ph / 2, 0), new Vector3(t, ph, t), c);
                    Box(root, new Vector3((outer + inner) / 2, ph - PanelH / 2 - 0.1f, 0), new Vector3(pw, PanelH, 0.04f), c * 0.9f);
                }
                _objects.Add(root.gameObject);
            }
            // Ground arrow pointing true north, 3 m in front-left of the viewer.
            var arrow = Box(transform, new Vector3(-3, 0.02f, 3), new Vector3(0.2f, 0.04f, 2.5f), SkiGateStyle.FinishBanner);
            _objects.Add(arrow);
        }

        public void Clear()
        {
            foreach (var o in _objects) if (o != null) Destroy(o);
            _objects.Clear();
        }

        GameObject Box(Transform parent, Vector3 pos, Vector3 size, Color color)
        {
            var go = GameObject.CreatePrimitive(PrimitiveType.Cube);
            Destroy(go.GetComponent<Collider>());
            go.transform.SetParent(parent, false);
            go.transform.localPosition = pos;
            go.transform.localScale = size;
            var r = go.GetComponent<Renderer>();
            if (baseMaterial != null) r.sharedMaterial = baseMaterial;
            r.GetPropertyBlock(_mpb);
            _mpb.SetColor(ColorId, color);
            r.SetPropertyBlock(_mpb);
            return go;
        }
    }
}
