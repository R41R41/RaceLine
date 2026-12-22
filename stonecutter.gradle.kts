// The active node is the version the shared sources are currently processed for (IDE view).
stonecutter active "26.4.1"

stonecutter parameters {
    swaps["mod_version"] = "\"${properties["mod.version"]}\";"
    swaps["minecraft"] = "\"${current.version}\";"
}
