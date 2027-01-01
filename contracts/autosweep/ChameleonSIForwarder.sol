// SPDX-License-Identifier: MIT
pragma solidity ^0.8.24;

/// @title ChameleonSIForwarder — one deposit address, one fixed destination.
/// @notice Original minimal implementation of the fixed-destination
/// forwarder pattern used by self-hosted payment gateways.
/// Design behaviours: verifying a token sweep by the forwarder's resulting
/// zero balance instead of trusting ERC-20 returndata, idempotent
/// empty sweeps, a native-received event for external indexers, and
/// reporting the pre-funded balance when a forwarder is deployed.
/// UNAUDITED: testnet first, audit before mainnet value.
///
/// Anyone may trigger a sweep; the funds can only ever go to the
/// immutable `destination`. A compromised relayer/server can waste its
/// own gas, it cannot redirect collections.
interface IERC20Minimal {
    function balanceOf(address account) external view returns (uint256);
    function transfer(address to, uint256 amount) external returns (bool);
}

contract ChameleonSIForwarder {
    address public immutable destination;
    uint256 private _lock;

    event NativeReceived(address indexed from, uint256 amount);
    event SweptNative(address indexed destination, uint256 amount);
    event SweptToken(address indexed token, address indexed destination, uint256 amount);
    /// @notice Unified sweep log (token = address(0) for native), so
    /// a relayer reconciles every sweep from one topic.
    event Swept(address indexed token, address indexed destination, uint256 amount);

    error ZeroDestination();
    error BurnDestination();
    error TransferFailed();
    error Reentrant();

    constructor(address destination_) {
        if (destination_ == address(0)) revert ZeroDestination();
        // Conventional burn address: no known key, so collections
        // sent there would be destroyed. Refuse it in the contract,
        // not only in operator configuration.
        if (destination_ == 0x000000000000000000000000000000000000dEaD) {
            revert BurnDestination();
        }
        destination = destination_;
    }

    /// @notice Emitting lets an external indexer that watches
    /// pre-deployed forwarders detect native payments from logs
    /// (including internal transfers). The bundled relayer does
    /// not subscribe to this log; it polls balances. Payments sent
    /// before deployment emit nothing; reconcile those from the
    /// balance and the factory's deployment event.
    receive() external payable {
        emit NativeReceived(msg.sender, msg.value);
    }

    /// @notice Unified entry point: collect(address(0)) sweeps the
    /// native coin, collect(token) sweeps that token. Relayers and
    /// scheduling code use one selector for both, on EVM and Tron.
    function collect(address token) external {
        if (token == address(0)) {
            _sweepNative();
        } else {
            _sweepToken(token);
        }
    }

    function sweepNative() external {
        _sweepNative();
    }

    function sweepToken(address token) external {
        _sweepToken(token);
    }

    function _sweepNative() internal {
        uint256 amount = address(this).balance;
        // Idempotent: a repeat sweep, or a re-entrant call from the
        // destination's receive hook while a sweep is in flight (the
        // balance is already debited), is a successful no-op rather
        // than a failed relayer task.
        if (amount == 0) return;
        if (_lock != 0) revert Reentrant();
        _lock = 1;
        (bool ok, ) = destination.call{value: amount}("");
        if (!ok) revert TransferFailed();
        _lock = 0;
        emit SweptNative(destination, amount);
        emit Swept(address(0), destination, amount);
    }

    function _sweepToken(address token) internal {
        // Lock BEFORE the first external call: balanceOf on a
        // hostile token is itself a re-entry point, and reading
        // the amount before locking lets a re-entrant sweep move
        // funds under a stale amount. The lock is released on the
        // empty no-op path; every revert path rolls it back.
        if (_lock != 0) revert Reentrant();
        _lock = 1;
        uint256 amount = IERC20Minimal(token).balanceOf(address(this));
        if (amount == 0) {
            _lock = 0;
            return;
        }
        // Do not trust ERC-20 returndata: real tokens return no bool
        // (USDT-style), return false, or return a malformed word, and
        // decoding a malformed word would revert every sweep and lock
        // the funds here forever. Verify the effect instead — after a
        // successful transfer the forwarder must hold none of the
        // token. A token that moves nothing, or only part, reverts.
        // One bounded exception: share-based rebasing tokens
        // (stETH-like) report balance as shares converted at a rate,
        // and transferring the full balance rounds the share amount
        // down, leaving a few base units that no transfer can move
        // (it converts to zero shares). Reverting on that residual
        // would lock the whole balance here forever, so a residual
        // of at most 2 base units, or at most one millionth of the
        // amount swept, is accepted as dust: it stays in the
        // forwarder and sweeps with the next payment.
        (bool ok, ) = token.call(
            abi.encodeWithSelector(IERC20Minimal.transfer.selector, destination, amount)
        );
        if (!ok) revert TransferFailed();
        uint256 residual = IERC20Minimal(token).balanceOf(address(this));
        if (residual > 2 && residual * 1_000_000 > amount) revert TransferFailed();
        _lock = 0;
        emit SweptToken(token, destination, amount);
        emit Swept(token, destination, amount);
    }
}

/// @notice CREATE2 factory: one forwarder per invoice salt, all bound to
/// the same immutable destination chosen at factory deployment. Changing
/// the collection wallet means deploying a new factory — by design.
contract ChameleonSIForwarderFactory {
    address public immutable destination;

    event ForwarderDeployed(
        address indexed forwarder, bytes32 indexed salt, uint256 initialNativeBalance
    );

    error ZeroDestination();
    error BurnDestination();

    constructor(address destination_) {
        if (destination_ == address(0)) revert ZeroDestination();
        if (destination_ == 0x000000000000000000000000000000000000dEaD) {
            revert BurnDestination();
        }
        destination = destination_;
    }

    function predict(bytes32 salt) public view returns (address) {
        bytes32 initHash = keccak256(
            abi.encodePacked(type(ChameleonSIForwarder).creationCode, abi.encode(destination))
        );
        return address(uint160(uint256(keccak256(
            abi.encodePacked(bytes1(0xff), address(this), salt, initHash)
        ))));
    }

    /// @notice Idempotent: deploying an existing forwarder returns it
    /// instead of reverting, so a relayer racing another deployer (anyone
    /// may deploy; the address commits to `destination`) does not record
    /// a failed task for a state that is already reached. Code at the
    /// predicted address can only be this factory's forwarder for `salt`.
    function deploy(bytes32 salt) external returns (address forwarder) {
        forwarder = predict(salt);
        if (forwarder.code.length != 0) return forwarder;
        forwarder = address(new ChameleonSIForwarder{salt: salt}(destination));
        emit ForwarderDeployed(forwarder, salt, forwarder.balance);
    }
}
