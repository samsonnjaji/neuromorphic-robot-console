"""Points of one OS1-64 scan (legacy packets) in the LiDAR frame, in metres."""
import numpy as np
def points(packets, m):
    alt, azi = np.radians(m['beam_altitude_angles']), np.radians(m['beam_azimuth_angles'])
    n = m['lidar_origin_to_beam_origin_mm'] / 1000
    col = packets[:, :12608].reshape(-1, 788)
    ok = col[:, 784:788].copy().view('<u4')[:, 0] == 0xFFFFFFFF
    enc = col[:, 12:16].copy().view('<u4')[:, 0]
    r = (col[:, 16:784].reshape(-1, 64, 12)[:, :, :4].copy().view('<u4')[:, :, 0] & 0xFFFFF) / 1000.0
    te = 2 * np.pi * (1 - enc[:, None] / 90112.0); a = te - azi[None]; d = r - n
    p = np.stack([d * np.cos(a) * np.cos(alt) + n * np.cos(te), d * np.sin(a) * np.cos(alt) + n * np.sin(te), d * np.sin(alt)[None]], -1)
    T = np.array(m['lidar_to_sensor_transform'], float).reshape(4, 4)
    return (p @ T[:3, :3].T + T[:3, 3] / 1000)[(r > 0.5) & ok[:, None]]
