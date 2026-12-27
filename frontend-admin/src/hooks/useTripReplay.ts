"use client";

import { useEffect, useState } from "react";

export function useTripReplay(totalPoints: number) {
  const [currentIndex, setCurrentIndex] = useState(0);
  const [isPlaying, setIsPlaying] = useState(false);
  const [speed, setSpeed] = useState<1 | 2 | 5 | 10>(2);

  useEffect(() => {
    setCurrentIndex(0);
    setIsPlaying(false);
  }, [totalPoints]);

  useEffect(() => {
    if (!isPlaying || totalPoints <= 1) return;
    const intervalMs = Math.max(80, Math.round(1000 / speed));
    const timer = setInterval(() => {
      setCurrentIndex((prev) => {
        if (prev >= totalPoints - 1) {
          setIsPlaying(false);
          return totalPoints - 1;
        }
        return prev + 1;
      });
    }, intervalMs);
    return () => clearInterval(timer);
  }, [isPlaying, speed, totalPoints]);

  const togglePlay = () => {
    if (totalPoints <= 1) return;
    if (currentIndex >= totalPoints - 1) {
      setCurrentIndex(0);
      setIsPlaying(true);
    } else {
      setIsPlaying((p) => !p);
    }
  };

  const reset = () => {
    setIsPlaying(false);
    setCurrentIndex(0);
  };

  return {
    currentIndex,
    setCurrentIndex,
    isPlaying,
    speed,
    setSpeed,
    togglePlay,
    reset,
  };
}
