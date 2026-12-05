// EditMode tests (Window > General > Test Runner). Pure NUnit: also run outside Unity in CI.
using System;
using System.Collections.Generic;
using NUnit.Framework;
using SkiGates.Core;

namespace SkiGates.Tests
{
    public class CoreTests
    {
        static void Run(RunSession s, double seconds)
        {
            for (double t = 0; t < seconds; t += 1.0 / 60) s.Update(1.0 / 60);
        }

        [Test]
        public void GatesAlternateRedBlueAndSides()
        {
            foreach (var level in CourseLevel.All)
            {
                var c = Course.Generate(level);
                Assert.AreEqual(level.GateCount, c.Gates.Count);
                for (int i = 0; i < c.Gates.Count; i++)
                {
                    Assert.AreEqual(i % 2 == 0 ? GateColor.Red : GateColor.Blue, c.Gates[i].Color);
                    if (i > 0)
                    {
                        Assert.Greater(c.Gates[i].DistanceM, c.Gates[i - 1].DistanceM + 5);
                        Assert.Less(c.Gates[i].CenterX * c.Gates[i - 1].CenterX, 0);
                    }
                }
            }
        }

        [Test]
        public void RacingLinePassesGateCentres()
        {
            var c = Course.Generate(CourseLevel.Advanced);
            foreach (var g in c.Gates) Assert.AreEqual(g.CenterX, c.LateralAt(g.DistanceM), 1e-9);
        }

        [Test]
        public void FullRunCountsAllGatesAndFinishes()
        {
            var s = new RunSession(CourseLevel.Advanced);
            var passed = new List<int>();
            bool finished = false;
            s.GatePassed += g => passed.Add(g.Index);
            s.Finished += () => finished = true;
            s.Start();
            Run(s, 300);
            Assert.AreEqual(RunStatus.Finished, s.Status);
            Assert.IsTrue(finished);
            Assert.AreEqual(CourseLevel.Advanced.GateCount, passed.Count);
            for (int i = 0; i < passed.Count; i++) Assert.AreEqual(i, passed[i]);
            Assert.AreEqual(GateColor.Finish, s.CurrentGateColor);
        }

        [Test]
        public void PauseFreezesRun()
        {
            var s = new RunSession(CourseLevel.Beginner);
            s.Start(); Run(s, 3); s.Pause();
            double d = s.DistanceM, t = s.ElapsedSeconds;
            Run(s, 2);
            Assert.AreEqual(d, s.DistanceM); Assert.AreEqual(t, s.ElapsedSeconds);
            Assert.AreEqual(0, s.Motion.SpeedKmh, 1e-9);
        }

        [Test]
        public void SpeedClampedAndCourseSwitchRules()
        {
            var s = new RunSession(CourseLevel.Beginner);
            for (int i = 0; i < 50; i++) s.AdjustSpeed(5);
            Assert.AreEqual(CourseLevel.Beginner.MaxSpeedKmh, s.Motion.TargetKmh);
            s.Start();
            Assert.IsFalse(s.SelectLevel(CourseLevel.Advanced));
            s.Pause();
            Assert.IsTrue(s.SelectLevel(CourseLevel.Advanced));
            Assert.AreSame(CourseLevel.Advanced, s.Course.Level);
            Assert.AreEqual(RunStatus.Ready, s.Status);
        }

        [Test]
        public void NextGateColourAlternates()
        {
            var s = new RunSession(CourseLevel.Beginner);
            Assert.AreEqual(GateColor.Red, s.CurrentGateColor);
            s.Start();
            while (s.GatesPassed == 0) s.Update(1.0 / 60);
            Assert.AreEqual(GateColor.Blue, s.CurrentGateColor);
        }

        [Test]
        public void Formatting()
        {
            Assert.AreEqual("0:00.0", HudFormat.Time(0));
            Assert.AreEqual("1:07.4", HudFormat.Time(67.45));
            Assert.AreEqual("43", HudFormat.Speed(42.6));
            Assert.AreEqual("3/12", HudFormat.Gates(3, 12));
            Assert.AreEqual("PAUSED", HudFormat.Status(RunStatus.Paused));
        }

        [Test]
        public void TouchpadTapAndSwipes()
        {
            var p = new TouchpadGesture();
            // Tap: press and release with the finger barely moving.
            Assert.AreEqual(PadGesture.None, p.Update(true, 0.10f, 0.10f));
            Assert.AreEqual(PadGesture.None, p.Update(true, 0.12f, 0.08f));
            Assert.AreEqual(PadGesture.Tap, p.Update(false, 0f, 0f));
            // Swipe up.
            p.Update(true, 0f, -0.6f); p.Update(true, 0f, 0.1f); p.Update(true, 0.05f, 0.7f);
            Assert.AreEqual(PadGesture.SwipeUp, p.Update(false, 0f, 0f));
            // Swipe left.
            p.Update(true, 0.7f, 0f); p.Update(true, -0.5f, 0.1f);
            Assert.AreEqual(PadGesture.SwipeLeft, p.Update(false, 0f, 0f));
            // Trigger pressed a frame before the axis reports a position: still a tap.
            p.Update(true, 0f, 0f); p.Update(true, 0.3f, 0.3f);
            Assert.AreEqual(PadGesture.Tap, p.Update(false, 0f, 0f));
            // Nothing pressed: no gesture.
            Assert.AreEqual(PadGesture.None, p.Update(false, 0f, 0f));
        }
    }
}
