package com.greenmobility.modules.fraud.ml.model;

import java.util.*;

/**
 * Pure-Java Isolation Forest (Liu et al., 2008) with XAI feature contributions.
 * Defaults: T = 100 trees, subsample size psi = 256, max height = ceil(log2(psi)) = 8.
 */
public class IsolationForestModel {

    private static final double EULER_MASCHERONI = 0.5772156649;

    public static final int DEFAULT_NUM_TREES = 100;
    public static final int DEFAULT_SUBSAMPLE_SIZE = 256;

    private final int numTrees;
    private final int subsampleSize;
    private final int maxDepth;
    private final List<String> featureNames;
    private final List<Node> trees = new ArrayList<>();
    private double[] means = new double[0];
    private double[] stds = new double[0];
    private int trainingSize = 0;

    private sealed interface Node permits SplitNode, LeafNode {}

    private record SplitNode(int featureIndex, double splitValue, Node left, Node right) implements Node {}

    private record LeafNode(int size) implements Node {}

    public IsolationForestModel(List<String> featureNames) {
        this(featureNames, DEFAULT_NUM_TREES, DEFAULT_SUBSAMPLE_SIZE);
    }

    public IsolationForestModel(List<String> featureNames, int numTrees, int subsampleSize) {
        this.featureNames = List.copyOf(featureNames);
        this.numTrees = Math.max(10, numTrees);
        this.subsampleSize = Math.max(16, subsampleSize);
        this.maxDepth = (int) Math.ceil(Math.log(this.subsampleSize) / Math.log(2));
    }

    public void fit(List<double[]> samples, long seed) {
        if (samples == null || samples.isEmpty()) {
            throw new IllegalArgumentException("Training samples must not be empty");
        }
        int dim = featureNames.size();
        this.trainingSize = samples.size();
        computeStats(samples, dim);

        trees.clear();
        Random rng = new Random(seed);
        int effectiveSample = Math.min(subsampleSize, samples.size());

        for (int t = 0; t < numTrees; t++) {
            List<double[]> sub = sampleWithoutReplacement(samples, effectiveSample, rng);
            trees.add(buildTree(sub, 0, dim, rng));
        }
    }

    public double score(double[] x) {
        if (trees.isEmpty()) {
            return 0.0;
        }
        double totalPath = 0.0;
        for (Node root : trees) {
            totalPath += pathLength(x, root, 0, null);
        }
        double avgPath = totalPath / trees.size();
        double cNorm = c(Math.min(subsampleSize, Math.max(2, trainingSize)));
        if (cNorm <= 0.0) {
            return 0.0;
        }
        double score = Math.pow(2.0, -avgPath / cNorm);
        return Math.max(0.0, Math.min(1.0, score));
    }

    /**
     * Explainable AI feature contribution breakdown summing to 100.0%.
     * Combines tree split-isolation weights with standardized deviation magnitude (|z-score|).
     */
    public Map<String, Double> explain(double[] x) {
        int dim = featureNames.size();
        double[] rawWeights = new double[dim];
        double[] splitHits = new double[dim];

        for (Node root : trees) {
            pathLength(x, root, 0, splitHits);
        }

        double sum = 0.0;
        for (int i = 0; i < dim; i++) {
            double z = stds[i] > 1e-6 ? Math.abs((x[i] - means[i]) / stds[i]) : Math.abs(x[i] - means[i]);
            // Emphasize features that both deviate strongly AND isolate early across trees
            double isolationWeight = (splitHits[i] / Math.max(1, numTrees)) + 0.25;
            rawWeights[i] = z * isolationWeight;
            sum += rawWeights[i];
        }

        Map<String, Double> contributions = new LinkedHashMap<>();
        if (sum <= 1e-9) {
            double even = Math.round((100.0 / dim) * 100.0) / 100.0;
            for (String name : featureNames) {
                contributions.put(name, even);
            }
            return contributions;
        }

        double assigned = 0.0;
        for (int i = 0; i < dim; i++) {
            double pct = (i == dim - 1)
                    ? Math.max(0.0, Math.round((100.0 - assigned) * 100.0) / 100.0)
                    : Math.round((rawWeights[i] / sum * 100.0) * 100.0) / 100.0;
            assigned += pct;
            contributions.put(featureNames.get(i), pct);
        }
        return contributions;
    }

    public int getNumTrees() {
        return numTrees;
    }

    public int getSubsampleSize() {
        return subsampleSize;
    }

    public int getTrainingSize() {
        return trainingSize;
    }

    public List<String> getFeatureNames() {
        return featureNames;
    }

    public static double c(int n) {
        if (n > 2) {
            return 2.0 * harmonic(n - 1) - (2.0 * (n - 1.0)) / n;
        }
        if (n == 2) {
            return 1.0;
        }
        return 0.0;
    }

    private static double harmonic(int i) {
        return Math.log(i) + EULER_MASCHERONI;
    }

    private Node buildTree(List<double[]> data, int depth, int dim, Random rng) {
        if (depth >= maxDepth || data.size() <= 1) {
            return new LeafNode(data.size());
        }

        // Pick a random feature with non-zero spread
        int chosenFeature = -1;
        double minVal = 0.0, maxVal = 0.0;
        for (int attempt = 0; attempt < dim; attempt++) {
            int f = rng.nextInt(dim);
            double lo = Double.POSITIVE_INFINITY;
            double hi = Double.NEGATIVE_INFINITY;
            for (double[] row : data) {
                lo = Math.min(lo, row[f]);
                hi = Math.max(hi, row[f]);
            }
            if (hi > lo) {
                chosenFeature = f;
                minVal = lo;
                maxVal = hi;
                break;
            }
        }
        if (chosenFeature < 0) {
            return new LeafNode(data.size());
        }

        double splitValue = minVal + rng.nextDouble() * (maxVal - minVal);
        List<double[]> left = new ArrayList<>();
        List<double[]> right = new ArrayList<>();
        for (double[] row : data) {
            if (row[chosenFeature] < splitValue) {
                left.add(row);
            } else {
                right.add(row);
            }
        }
        if (left.isEmpty() || right.isEmpty()) {
            return new LeafNode(data.size());
        }
        return new SplitNode(
                chosenFeature,
                splitValue,
                buildTree(left, depth + 1, dim, rng),
                buildTree(right, depth + 1, dim, rng)
        );
    }

    private double pathLength(double[] x, Node node, int depth, double[] splitHits) {
        if (node instanceof LeafNode leaf) {
            return depth + c(leaf.size());
        }
        SplitNode split = (SplitNode) node;
        if (splitHits != null) {
            // Earlier splits get slightly higher credit for isolating the sample
            splitHits[split.featureIndex()] += 1.0 / (depth + 1.0);
        }
        if (x[split.featureIndex()] < split.splitValue()) {
            return pathLength(x, split.left(), depth + 1, splitHits);
        }
        return pathLength(x, split.right(), depth + 1, splitHits);
    }

    private void computeStats(List<double[]> samples, int dim) {
        means = new double[dim];
        stds = new double[dim];
        for (double[] row : samples) {
            for (int i = 0; i < dim; i++) {
                means[i] += row[i];
            }
        }
        for (int i = 0; i < dim; i++) {
            means[i] /= samples.size();
        }
        for (double[] row : samples) {
            for (int i = 0; i < dim; i++) {
                double d = row[i] - means[i];
                stds[i] += d * d;
            }
        }
        for (int i = 0; i < dim; i++) {
            stds[i] = Math.sqrt(stds[i] / Math.max(1, samples.size()));
        }
    }

    private List<double[]> sampleWithoutReplacement(List<double[]> pool, int k, Random rng) {
        if (pool.size() <= k) {
            return new ArrayList<>(pool);
        }
        List<Integer> indices = new ArrayList<>(pool.size());
        for (int i = 0; i < pool.size(); i++) {
            indices.add(i);
        }
        for (int i = 0; i < k; i++) {
            int j = i + rng.nextInt(pool.size() - i);
            Collections.swap(indices, i, j);
        }
        List<double[]> result = new ArrayList<>(k);
        for (int i = 0; i < k; i++) {
            result.add(pool.get(indices.get(i)));
        }
        return result;
    }
}
