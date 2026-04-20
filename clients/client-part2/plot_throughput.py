import csv
import matplotlib.pyplot as plt
import sys

def plot_throughput(csv_file):
    """
    Plot instantaneous throughput (requests completed per second) over time.
    Each request's completion time = startTime + latency.
    We bucket completions into 1-second intervals.
    """
    completion_times = []

    with open(csv_file, 'r') as f:
        reader = csv.DictReader(f)
        for row in reader:
            start = int(row['startTime'])
            latency = int(row['latency'])
            completion_times.append(start + latency)

    # Convert to seconds relative to the earliest completion
    min_time = min(completion_times)
    relative_seconds = [(t - min_time) / 1000.0 for t in completion_times]

    # Bucket into 1-second intervals
    max_sec = int(max(relative_seconds)) + 1
    buckets = [0] * max_sec
    for s in relative_seconds:
        idx = int(s)
        if idx < max_sec:
            buckets[idx] += 1

    # Plot
    plt.figure(figsize=(12, 6))
    plt.plot(range(max_sec), buckets, linewidth=0.8, color='#2196F3')
    plt.fill_between(range(max_sec), buckets, alpha=0.3, color='#2196F3')
    plt.xlabel('Time (seconds)', fontsize=12)
    plt.ylabel('Throughput (requests/sec)', fontsize=12)
    plt.title('Instantaneous Throughput Over Time (32 Threads)', fontsize=14)
    plt.grid(True, alpha=0.3)
    plt.tight_layout()
    plt.savefig('throughput_plot.png', dpi=150)
    plt.show()
    print(f"Plot saved to throughput_plot.png")

if __name__ == '__main__':
    csv_file = sys.argv[1] if len(sys.argv) > 1 else 'records.csv'
    plot_throughput(csv_file)