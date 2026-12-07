using System.Collections.Generic;
using SkiGates.Core;
using UnityEngine;

namespace SkiGates
{
    /// <summary>
    /// Places a <see cref="GeoCourse"/> in world space: +X = east, +Z = north,
    /// 1 unit = 1 m, origin = the viewer. Rotate this transform about Y to align
    /// north with the head-tracking frame (see <see cref="GeoViewerApp"/>).
    /// </summary>
    public sealed class GeoCourseView : MonoBehaviour
    {
        public Material baseMaterial;
        static readonly int ColorId = Shader.PropertyToID("_Color");
        MaterialPropertyBlock _mpb;
        readonly List<GameObject> _objects = new List<GameObject>();

        public void Build(GeoCourse course, LocalProjection proj, double viewerEast, double viewerNorth)
        {
            Clear();
            _mpb ??= new MaterialPropertyBlock();
            for (int i = 0; i < course.Gates.Count; i++)
            {
                var g = course.Gates[i];
                proj.ToLocal(g.Point, out double e, out double n);
                var root = new GameObject("Gate " + (i + 1)).transform;
                root.SetParent(transform, false);
                root.localPosition = new Vector3((float)(e - viewerEast), 0, (float)(n - viewerNorth));
                // Unity yaw is clockwise from +Z (north) seen from above, like a compass bearing.
                root.localRotation = Quaternion.Euler(0, (float)course.DirectionDeg(i), 0);
                var c = g.Color == GateColor.Red ? SkiGateStyle.Red : SkiGateStyle.Blue;
                // On the additive display dimmer = more see-through: surveyed gates full strength,
                // map estimates dimmer, planned gates faint. None of them is anchored to the real pole.
                if (g.Source == GateSource.MapEstimate) c *= 0.6f;
                else if (g.Source == GateSource.Planned) c *= 0.35f;
                float half = (float)g.WidthM / 2, t = SkiGateStyle.PoleThickness, ph = SkiGateStyle.PoleHeight, pan = SkiGateStyle.PanelHeight;
                Box(root, new Vector3(-half, ph / 2, 0), new Vector3(t, ph, t), c);
                Box(root, new Vector3(half, ph / 2, 0), new Vector3(t, ph, t), c);
                Box(root, new Vector3(0, ph - pan / 2 - 0.05f, 0), new Vector3((float)g.WidthM - t, pan, 0.04f), c * 0.9f);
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
