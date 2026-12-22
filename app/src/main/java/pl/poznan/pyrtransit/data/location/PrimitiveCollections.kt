package pl.poznan.pyrtransit.data.location

private const val EMPTY_HASH_KEY: Int = Int.MIN_VALUE

private fun mixHash(value: Int): Int {
    var hash = value * -1640531527
    hash = hash xor (hash ushr 16)
    return hash
}

private fun nextPowerOfTwo(size: Int): Int {
    var value = size.coerceAtLeast(16) - 1
    value = value or (value ushr 1)
    value = value or (value ushr 2)
    value = value or (value ushr 4)
    value = value or (value ushr 8)
    value = value or (value ushr 16)
    return value + 1
}

/** Примитивная двоичная min-heap для A* без boxing `Int`/`Float`. */
internal class PrimitiveMinHeap(initialCapacity: Int) {
    private var nodes = IntArray(initialCapacity)
    private var priorities = FloatArray(initialCapacity)
    private var size = 0
    var lastPoppedPriority: Float = 0f
        private set

    fun isEmpty(): Boolean = size == 0

    fun push(node: Int, priority: Float) {
        if (size == nodes.size) {
            nodes = nodes.copyOf(nodes.size * 2)
            priorities = priorities.copyOf(priorities.size * 2)
        }
        var index = size++
        nodes[index] = node
        priorities[index] = priority
        while (index > 0) {
            val parent = (index - 1) ushr 1
            if (priorities[parent] <= priorities[index]) break
            swap(index, parent)
            index = parent
        }
    }

    fun popNode(): Int {
        val topNode = nodes[0]
        lastPoppedPriority = priorities[0]
        val lastIdx = --size
        if (lastIdx > 0) {
            nodes[0] = nodes[lastIdx]
            priorities[0] = priorities[lastIdx]
            var index = 0
            while (true) {
                val left = (index shl 1) + 1
                if (left >= size) break
                val right = left + 1
                val smallest = if (right < size && priorities[right] < priorities[left]) right else left
                if (priorities[index] <= priorities[smallest]) break
                swap(index, smallest)
                index = smallest
            }
        }
        return topNode
    }

    private fun swap(a: Int, b: Int) {
        val tempNode = nodes[a]
        nodes[a] = nodes[b]
        nodes[b] = tempNode
        val tempPriority = priorities[a]
        priorities[a] = priorities[b]
        priorities[b] = tempPriority
    }
}

/** Открытая примитивная хеш-таблица `Int -> Float` для gScore в A*. */
internal class PrimitiveIntFloatMap(initialCapacity: Int) {
    private var mask = nextPowerOfTwo(initialCapacity) - 1
    private var keys = IntArray(mask + 1) { EMPTY_HASH_KEY }
    private var values = FloatArray(mask + 1)
    private var size = 0

    fun getOrDefault(key: Int, default: Float): Float {
        var slot = mixHash(key) and mask
        while (true) {
            val existingKey = keys[slot]
            if (existingKey == EMPTY_HASH_KEY) return default
            if (existingKey == key) return values[slot]
            slot = (slot + 1) and mask
        }
    }

    fun put(key: Int, value: Float) {
        if ((size + 1) * 10 >= keys.size * 7) rehash()
        var slot = mixHash(key) and mask
        while (true) {
            val existingKey = keys[slot]
            if (existingKey == EMPTY_HASH_KEY) {
                keys[slot] = key
                values[slot] = value
                size++
                return
            }
            if (existingKey == key) {
                values[slot] = value
                return
            }
            slot = (slot + 1) and mask
        }
    }

    private fun rehash() {
        val oldKeys = keys
        val oldVals = values
        val newCap = oldKeys.size * 2
        mask = newCap - 1
        keys = IntArray(newCap) { EMPTY_HASH_KEY }
        values = FloatArray(newCap)
        size = 0
        for (i in oldKeys.indices) {
            val existingKey = oldKeys[i]
            if (existingKey != EMPTY_HASH_KEY) put(existingKey, oldVals[i])
        }
    }
}

/** Открытая примитивная хеш-таблица `Int -> Int` для восстановления пути в A*. */
internal class PrimitiveIntIntMap(initialCapacity: Int) {
    private var mask = nextPowerOfTwo(initialCapacity) - 1
    private var keys = IntArray(mask + 1) { EMPTY_HASH_KEY }
    private var values = IntArray(mask + 1)
    private var size = 0

    fun getOrDefault(key: Int, default: Int): Int {
        var slot = mixHash(key) and mask
        while (true) {
            val existingKey = keys[slot]
            if (existingKey == EMPTY_HASH_KEY) return default
            if (existingKey == key) return values[slot]
            slot = (slot + 1) and mask
        }
    }

    fun put(key: Int, value: Int) {
        if ((size + 1) * 10 >= keys.size * 7) rehash()
        var slot = mixHash(key) and mask
        while (true) {
            val existingKey = keys[slot]
            if (existingKey == EMPTY_HASH_KEY) {
                keys[slot] = key
                values[slot] = value
                size++
                return
            }
            if (existingKey == key) {
                values[slot] = value
                return
            }
            slot = (slot + 1) and mask
        }
    }

    private fun rehash() {
        val oldKeys = keys
        val oldVals = values
        val newCap = oldKeys.size * 2
        mask = newCap - 1
        keys = IntArray(newCap) { EMPTY_HASH_KEY }
        values = IntArray(newCap)
        size = 0
        for (i in oldKeys.indices) {
            val existingKey = oldKeys[i]
            if (existingKey != EMPTY_HASH_KEY) put(existingKey, oldVals[i])
        }
    }
}

internal class PrimitiveIntSet(initialCapacity: Int = 64) {
    private var keys: IntArray
    private var mask: Int
    var size: Int = 0
        private set

    init {
        val capacity = nextPowerOfTwo(initialCapacity * 2)
        keys = IntArray(capacity) { EMPTY_HASH_KEY }
        mask = capacity - 1
    }

    fun contains(key: Int): Boolean {
        var slot = mixHash(key) and mask
        while (true) {
            val existingKey = keys[slot]
            if (existingKey == key) return true
            if (existingKey == EMPTY_HASH_KEY) return false
            slot = (slot + 1) and mask
        }
    }

    fun add(key: Int): Boolean {
        if ((size + 1) * 10 >= keys.size * 7) rehash()
        var slot = mixHash(key) and mask
        while (true) {
            val existingKey = keys[slot]
            if (existingKey == key) return false
            if (existingKey == EMPTY_HASH_KEY) {
                keys[slot] = key
                size++
                return true
            }
            slot = (slot + 1) and mask
        }
    }

    private fun rehash() {
        val oldKeys = keys
        val newCap = oldKeys.size * 2
        mask = newCap - 1
        keys = IntArray(newCap) { EMPTY_HASH_KEY }
        size = 0
        for (existingKey in oldKeys) {
            if (existingKey != EMPTY_HASH_KEY) add(existingKey)
        }
    }
}
