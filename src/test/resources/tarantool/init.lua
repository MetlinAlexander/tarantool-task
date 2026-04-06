box.cfg{
    listen = 3301
}

box.once("bootstrap_kv_space_v1", function()
    local kv = box.schema.space.create('KV', { if_not_exists = true })
    kv:format({
        { name = 'key', type = 'string' },
        { name = 'value', type = 'varbinary', is_nullable = true }
    })

    kv:create_index('primary', {
        parts = { { field = 'key', type = 'string' } },
        if_not_exists = true
    })

    box.schema.user.grant('guest', 'read,write,execute', 'universe', nil, { if_not_exists = true })
end)

local function kv_space(space_name)
    local space = box.space[space_name]
    if space == nil then
        error("Space '" .. tostring(space_name) .. "' not found")
    end
    return space
end

function kv_put(space_name, key, value)
    local space = kv_space(space_name)
    local existed = space:get({ key }) ~= nil
    local stored = value
    if stored == nil then
        stored = box.NULL
    end
    space:replace({ key, stored })
    return existed
end

function kv_get(space_name, key)
    local space = kv_space(space_name)
    local tuple = space:get({ key })
    if tuple == nil then
        return false, false, box.NULL
    end

    local value = tuple[2]
    if value == nil or value == box.NULL then
        return true, true, box.NULL
    end

    return true, false, value
end

function kv_delete(space_name, key)
    local space = kv_space(space_name)
    local tuple = space:delete({ key })
    return tuple ~= nil
end

function kv_range(space_name, key_since, key_to, after_key, limit)
    local space = kv_space(space_name)
    local batch_limit = tonumber(limit) or 500
    local result = {}
    local iter_start = key_since

    if after_key ~= nil then
        iter_start = after_key
    end

    for _, tuple in space.index.primary:pairs(iter_start, { iterator = 'GE' }) do
        local key = tuple[1]

        if key < key_since then
            goto continue
        end

        if after_key ~= nil and key <= after_key then
            goto continue
        end

        if key > key_to then
            break
        end

        local value = tuple[2]
        local is_null = value == nil or value == box.NULL
        table.insert(result, { key, is_null, is_null and box.NULL or value })

        if #result >= batch_limit then
            break
        end

        ::continue::
    end

    return result
end

function kv_count(space_name)
    local space = kv_space(space_name)
    return space:count()
end

print("Tarantool KV initialized")
require('console').start()
